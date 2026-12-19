# Neo4j 恢复脚本（neo4j-admin database load，从 deploy/neo4j/backups 的 .dump 恢复）
# 说明：
#   1. 恢复会覆盖当前 Neo4j 数据库，执行前请确认备份文件与目标环境（dev/test/prod）；
#   2. 主恢复路径仍是从 MySQL 全量重建（管理后台重建接口），dump 恢复用于实例级回滚；
#   3. 脚本会短暂停止容器，恢复完成后自动拉起并输出节点数。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/restore-neo4j.ps1 [-DumpFile <路径>]
param(
    [string]$DumpFile = '',
    [string]$ContainerName = 'researchos-neo4j',
    [string]$Image = 'neo4j:5.26-community',
    [string]$BackupsDir = '',
    [int]$WaitSeconds = 120
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $BackupsDir) { $BackupsDir = Join-Path $root 'deploy\neo4j\backups' }

if (-not $DumpFile) {
    $latest = Get-ChildItem -Path $BackupsDir -Filter '*.dump' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $latest) { throw ("备份目录中没有 .dump 文件：{0}" -f $BackupsDir) }
    $DumpFile = $latest.FullName
}
if (-not (Test-Path $DumpFile)) { throw ("备份文件不存在：{0}" -f $DumpFile) }
if ((Get-Item $DumpFile).Length -le 0) { throw ("备份文件为空：{0}" -f $DumpFile) }

function Read-Neo4jCredentials {
    $envFile = Join-Path $root 'deploy\neo4j\.env.neo4j'
    $map = @{ NEO4J_USER = 'neo4j'; NEO4J_PASSWORD = '' }
    if (Test-Path $envFile) {
        Get-Content -Path $envFile -Encoding UTF8 | ForEach-Object {
            $line = $_.Trim()
            if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
                $idx = $line.IndexOf('=')
                $key = $line.Substring(0, $idx).Trim()
                $value = $line.Substring($idx + 1).Trim().Trim('"').Trim("'")
                if ($key) { $map[$key] = $value }
            }
        }
    }
    return $map
}

function Wait-Neo4jReady {
    param([int]$TimeoutSeconds)
    $creds = Read-Neo4jCredentials
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        while ((Get-Date) -lt $deadline) {
            $null = & docker exec $ContainerName cypher-shell -u $creds['NEO4J_USER'] `
                -p $creds['NEO4J_PASSWORD'] 'RETURN 1 AS ok' 2>&1
            if ($LASTEXITCODE -eq 0) { return $true }
            Start-Sleep -Seconds 2
        }
        return $false
    } finally {
        $ErrorActionPreference = $previous
    }
}

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw '未找到 docker 命令，请先确认 Docker Desktop 已启动'
}
$inspect = & docker inspect -f '{{.State.Running}}' $ContainerName 2>&1
if ($LASTEXITCODE -ne 0) {
    throw ("Neo4j 容器不存在或不可访问：{0}`n{1}" -f $ContainerName, ($inspect -join "`n"))
}
$wasRunning = (($inspect | Select-Object -First 1).Trim() -eq 'true')

$staging = Join-Path $env:TEMP ("neo4j-restore-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $staging -Force | Out-Null
Copy-Item -Path $DumpFile -Destination (Join-Path $staging 'neo4j.dump') -Force

try {
    if ($wasRunning) {
        Write-Host ("停止容器 {0}（load 要求数据库未挂载运行）..." -f $ContainerName)
        & docker stop $ContainerName | Out-Null
        if ($LASTEXITCODE -ne 0) { throw '停止 Neo4j 容器失败' }
    }
    Write-Host ("执行 neo4j-admin database load（来源：{0}）..." -f $DumpFile)
    $loadArgs = @(
        'run', '--rm', '--volumes-from', $ContainerName,
        '-v', ("{0}:/restore" -f $staging),
        '--entrypoint', 'neo4j-admin', $Image,
        'database', 'load', 'neo4j', '--from-path=/restore', '--overwrite-destination=true'
    )
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $output = & docker @loadArgs 2>&1
    $loadCode = $LASTEXITCODE
    $ErrorActionPreference = $previous
    if ($loadCode -ne 0) {
        throw ("neo4j-admin load 失败：{0}" -f ($output -join "`n"))
    }
} finally {
    Write-Host ("启动容器 {0} 并等待就绪..." -f $ContainerName)
    & docker start $ContainerName | Out-Null
    $ready = Wait-Neo4jReady -TimeoutSeconds $WaitSeconds
    Remove-Item -Path $staging -Recurse -Force -ErrorAction SilentlyContinue
    if (-not $ready) {
        throw 'Neo4j 容器已启动，但在等待时间内未通过 cypher-shell 检查'
    }
}

$creds = Read-Neo4jCredentials
$previous = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$counts = & docker exec $ContainerName cypher-shell -u $creds['NEO4J_USER'] -p $creds['NEO4J_PASSWORD'] `
    'MATCH (n) RETURN count(n) AS nodes' 2>&1
$countCode = $LASTEXITCODE
$ErrorActionPreference = $previous
if ($countCode -ne 0) {
    throw ("恢复后节点统计失败：{0}" -f ($counts -join "`n"))
}
Write-Host 'Neo4j 恢复完成，当前节点统计：' -ForegroundColor Green
$counts | ForEach-Object { Write-Host ("  {0}" -f $_) }
exit 0
