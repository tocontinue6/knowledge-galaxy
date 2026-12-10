# 数据库备份脚本（mysqldump）
# 功能：读取 .env.local -> 按 APP_ENV 选择库与备份目录 -> 导出结构与数据 -> 可选压缩/清理
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-db.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-db.ps1 -Compress
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/backup-db.ps1 -KeepDays 30
# 目录：database/backup/{dev|test|prod}（环境隔离，禁止跨环境恢复）
# 恢复：
#   mysql -h <host> -P <port> -u <user> -p <database> < 备份文件.sql

param(
    [string]$EnvFile = (Join-Path (Split-Path -Parent $PSScriptRoot) '.env.local'),
    [string]$OutputDir = '',
    [string]$MysqldumpPath = '',
    [switch]$Compress,
    [int]$KeepDays = 0
)

$ErrorActionPreference = 'Stop'

function Read-EnvFile {
    param([string]$Path)
    if (-not (Test-Path $Path)) {
        throw "未找到环境变量文件：$Path"
    }
    $map = @{}
    Get-Content -Path $Path -Encoding UTF8 | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
            $idx = $line.IndexOf('=')
            $key = $line.Substring(0, $idx).Trim()
            $value = $line.Substring($idx + 1).Trim().Trim('"').Trim("'")
            if ($key) { $map[$key] = $value }
        }
    }
    return $map
}

function Resolve-Mysqldump {
    param([string]$Explicit)
    if ($Explicit) {
        if (-not (Test-Path $Explicit)) { throw "指定的 mysqldump 不存在：$Explicit" }
        return $Explicit
    }
    $cmd = Get-Command mysqldump.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $installRoot = 'C:\Program Files\MySQL'
    if (Test-Path $installRoot) {
        $candidates = Get-ChildItem $installRoot -Directory | Sort-Object Name -Descending |
            ForEach-Object { Join-Path $_.FullName 'bin\mysqldump.exe' } |
            Where-Object { Test-Path $_ }
        if ($candidates) { return $candidates[0] }
    }
    throw '未找到 mysqldump.exe，请用 -MysqldumpPath 指定完整路径'
}

$env = Read-EnvFile -Path $EnvFile
foreach ($key in @('DB_HOST', 'DB_PORT', 'DB_USERNAME')) {
    if (-not $env.ContainsKey($key) -or -not $env[$key]) {
        throw ".env.local 缺少必要配置：$key"
    }
}

# 环境隔离：库名与备份目录都由 APP_ENV 推导，DB_NAME 仅作为显式覆盖
$envName = if ($env.ContainsKey('APP_ENV') -and $env['APP_ENV']) { $env['APP_ENV'] } else { 'dev' }
$database = if ($env.ContainsKey('DB_NAME') -and $env['DB_NAME']) {
    $env['DB_NAME']
} else {
    "research_os_$envName"
}
$expectedDatabase = "research_os_$envName"
if ($database -ne $expectedDatabase) {
    Write-Warning ("当前 DB_NAME={0} 与 APP_ENV={1} 的默认库名 {2} 不一致，请确认不是跨环境备份" -f $database, $envName, $expectedDatabase)
}
if (-not $OutputDir) {
    $OutputDir = Join-Path (Split-Path -Parent $PSScriptRoot) "database\backup\$envName"
}

$mysqldump = Resolve-Mysqldump -Explicit $MysqldumpPath
if (-not (Test-Path $OutputDir)) {
    New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
}
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$sqlFile = Join-Path $OutputDir "$database-$stamp.sql"
$errFile = Join-Path $env:TEMP ("mysqldump-err-" + [guid]::NewGuid().ToString('N') + ".log")

# 凭据写入临时客户端配置文件，避免密码出现在命令行与进程列表中
$tempCnf = Join-Path $env:TEMP ("mysqldump-" + [guid]::NewGuid().ToString('N') + ".cnf")
$cnfLines = @(
    '[client]',
    "host=$($env['DB_HOST'])",
    "port=$($env['DB_PORT'])",
    "user=$($env['DB_USERNAME'])",
    "password=`"$($env['DB_PASSWORD'])`"",
    'default-character-set=utf8mb4'
)

try {
    [System.IO.File]::WriteAllLines($tempCnf, $cnfLines, (New-Object System.Text.UTF8Encoding($false)))
    $argString = '--defaults-extra-file="' + $tempCnf + '" ' +
        '--single-transaction --routines --triggers --no-tablespaces ' +
        '--default-character-set=utf8mb4 ' + $database

    $proc = Start-Process -FilePath $mysqldump -ArgumentList $argString -NoNewWindow -Wait `
        -PassThru -RedirectStandardOutput $sqlFile -RedirectStandardError $errFile
    if ($proc.ExitCode -ne 0) {
        $detail = if (Test-Path $errFile) { (Get-Content $errFile -Raw).Trim() } else { '' }
        throw "mysqldump 执行失败（exit=$($proc.ExitCode)）：$detail"
    }

    $info = Get-Item $sqlFile
    if ($info.Length -le 0) {
        throw "备份文件为空：$sqlFile"
    }
    $tail = Get-Content $sqlFile -Tail 3 -Encoding UTF8
    if (-not ($tail -match 'Dump completed')) {
        Write-Warning '备份文件末尾未发现 "Dump completed"，请确认备份是否完整'
    }

    $resultFile = $sqlFile
    if ($Compress) {
        $zipFile = [System.IO.Path]::ChangeExtension($sqlFile, '.zip')
        Compress-Archive -Path $sqlFile -DestinationPath $zipFile -Force
        Remove-Item $sqlFile -Force
        $resultFile = $zipFile
        $info = Get-Item $zipFile
    }

    if ($KeepDays -gt 0) {
        $cutoff = (Get-Date).AddDays(-$KeepDays)
        $removed = 0
        Get-ChildItem $OutputDir -File | Where-Object { $_.LastWriteTime -lt $cutoff } | ForEach-Object {
            Remove-Item $_.FullName -Force
            $removed++
        }
        if ($removed -gt 0) { Write-Host ("已清理 {0} 天前的旧备份 {1} 个" -f $KeepDays, $removed) }
    }

    Write-Host ("备份完成：{0}（{1} KB）" -f $resultFile, [math]::Round($info.Length / 1KB, 1)) -ForegroundColor Green
    if ($Compress) {
        Write-Host ("恢复方式：先解压 {0}，再执行 mysql -h {1} -P {2} -u {3} -p {4} < 解压后的 .sql 文件" -f `
            $resultFile, $env['DB_HOST'], $env['DB_PORT'], $env['DB_USERNAME'], $database)
    } else {
        Write-Host ("恢复命令：mysql -h {0} -P {1} -u {2} -p {3} < `"{4}`"" -f `
            $env['DB_HOST'], $env['DB_PORT'], $env['DB_USERNAME'], $database, $resultFile)
    }
    exit 0
} finally {
    if (Test-Path $tempCnf) { Remove-Item $tempCnf -Force -ErrorAction SilentlyContinue }
    if (Test-Path $errFile) { Remove-Item $errFile -Force -ErrorAction SilentlyContinue }
}
