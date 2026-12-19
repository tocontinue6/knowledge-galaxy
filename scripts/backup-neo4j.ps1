# Neo4j 备份脚本（neo4j-admin database dump，产物落在容器外 deploy/neo4j/backups）
# 说明：
#   1. Community 版 dump 要求数据库未挂载运行，脚本会短暂停止容器，完成后自动拉起；
#   2. 备份窗口内图查询自动回退 MySQL，不影响业务读写；
#   3. Neo4j 仅为派生数据，主恢复路径仍是从 MySQL 全量重建（见运行手册）。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-neo4j.ps1 [-KeepDays 14]
param(
    [string]$ContainerName = 'researchos-neo4j',
    [string]$Image = 'neo4j:5.26-community',
    [string]$BackupsDir = '',
    [int]$KeepDays = 0,
    [int]$WaitSeconds = 120
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $BackupsDir) { $BackupsDir = Join-Path $root 'deploy\neo4j\backups' }
if (-not (Test-Path $BackupsDir)) {
    New-Item -ItemType Directory -Path $BackupsDir -Force | Out-Null
}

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

if ($wasRunning) {
    Write-Host ("停止容器 {0}（dump 要求数据库未挂载运行）..." -f $ContainerName)
    & docker stop $ContainerName | Out-Null
    if ($LASTEXITCODE -ne 0) { throw '停止 Neo4j 容器失败' }
}

try {
    Write-Host '执行 neo4j-admin database dump ...'
    $dumpArgs = @(
        'run', '--rm', '--volumes-from', $ContainerName,
        '--entrypoint', 'neo4j-admin', $Image,
        'database', 'dump', 'neo4j', '--to-path=/backups', '--overwrite-destination=true'
    )
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $output = & docker @dumpArgs 2>&1
    $dumpCode = $LASTEXITCODE
    $ErrorActionPreference = $previous
    if ($dumpCode -ne 0) {
        throw ("neo4j-admin dump 失败：{0}" -f ($output -join "`n"))
    }
} finally {
    if ($wasRunning) {
        Write-Host ("启动容器 {0} 并等待就绪..." -f $ContainerName)
        & docker start $ContainerName | Out-Null
        if (-not (Wait-Neo4jReady -TimeoutSeconds $WaitSeconds)) {
            Write-Warning 'Neo4j 容器已启动，但在等待时间内未通过 cypher-shell 检查，请手动确认'
        }
    }
}

$dumpFile = Join-Path $BackupsDir 'neo4j.dump'
if (-not (Test-Path $dumpFile)) { throw ("未找到备份产物：{0}" -f $dumpFile) }
$info = Get-Item $dumpFile
if ($info.Length -le 0) { throw ("备份文件为空：{0}" -f $dumpFile) }

$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$targetFile = Join-Path $BackupsDir ("neo4j-{0}.dump" -f $stamp)
if (Test-Path $targetFile) { $targetFile = Join-Path $BackupsDir ("neo4j-{0}-{1}.dump" -f $stamp, (Get-Random -Minimum 100 -Maximum 999)) }
Move-Item -Path $dumpFile -Destination $targetFile -Force

if ($KeepDays -gt 0) {
    $cutoff = (Get-Date).AddDays(-$KeepDays)
    $removed = 0
    Get-ChildItem $BackupsDir -File -Filter '*.dump' | Where-Object { $_.LastWriteTime -lt $cutoff } | ForEach-Object {
        Remove-Item $_.FullName -Force
        $removed++
    }
    if ($removed -gt 0) { Write-Host ("已清理 {0} 天前的旧备份 {1} 个" -f $KeepDays, $removed) }
}

Write-Host ("Neo4j 备份完成：{0}（{1} KB）" -f $targetFile, [math]::Round((Get-Item $targetFile).Length / 1KB, 1)) -ForegroundColor Green
Write-Host ("恢复方式：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/restore-neo4j.ps1 -DumpFile `"{0}`"" -f $targetFile)
exit 0
