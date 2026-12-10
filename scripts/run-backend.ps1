# 后端本地启动脚本（dev）
# 功能：加载 .env.local -> 终止占用 8080 的存量进程 -> 启动 jar -> 轮询健康检查
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-backend.ps1 -Foreground

param(
    [string]$EnvFile = (Join-Path (Split-Path -Parent $PSScriptRoot) '.env.local'),
    [int]$Port = 8080,
    [int]$WaitSeconds = 90,
    [switch]$Foreground
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
# 切到仓库根：.env.local、database/migration（Flyway）与 database/storage 都按仓库根相对定位
Set-Location -Path $repoRoot

function Read-EnvFile {
    param([string]$Path)
    if (-not (Test-Path $Path)) { return }
    Get-Content -Path $Path -Encoding UTF8 | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#')) {
            $idx = $line.IndexOf('=')
            if ($idx -gt 0) {
                $k = $line.Substring(0, $idx).Trim()
                $v = $line.Substring($idx + 1).Trim().Trim('"').Trim("'")
                if ($k) { [Environment]::SetEnvironmentVariable($k, $v, 'Process') }
            }
        }
    }
}

function Stop-Port {
    param([int]$TargetPort)
    $conns = Get-NetTCPConnection -LocalPort $TargetPort -State Listen -ErrorAction SilentlyContinue
    if (-not $conns) { return }
    $pids = $conns | Select-Object -ExpandProperty OwningProcess -Unique
    foreach ($processId in $pids) {
        try {
            $proc = Get-Process -Id $processId -ErrorAction Stop
            Write-Host ("[停止] 端口 {0} 被 {1}(PID {2}) 占用，先终止" -f $TargetPort, $proc.ProcessName, $processId) -ForegroundColor Yellow
            Stop-Process -Id $processId -Force
            Start-Sleep -Milliseconds 800
        } catch {
            Write-Host ("[警告] 无法终止 PID {0}" -f $processId) -ForegroundColor Yellow
        }
    }
}

Read-EnvFile -Path $EnvFile

$jar = Get-ChildItem -Path (Join-Path $repoRoot 'backend\target') -Filter 'research-os-*.jar' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike '*sources*' -and $_.Name -notlike '*javadoc*' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1

if (-not $jar) {
    Write-Host '未找到后端 jar，请先在 backend 目录执行：mvn -DskipTests package' -ForegroundColor Red
    exit 1
}

if (-not $env:DB_PASSWORD) {
    Write-Host '[提示] 未设置 DB_PASSWORD，若 MySQL 需要密码将启动失败。请在 .env.local 中填写。' -ForegroundColor Yellow
}

Stop-Port -TargetPort $Port

Write-Host ("[启动] {0}" -f $jar.FullName) -ForegroundColor Cyan
$logFile = Join-Path $repoRoot 'logs\backend-dev.log'
$logDir = Split-Path -Parent $logFile
if (-not (Test-Path $logDir)) { New-Item -ItemType Directory -Path $logDir -Force | Out-Null }

if ($Foreground) {
    & java -jar $jar.FullName --server.port=$Port
    exit $LASTEXITCODE
}

$process = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar.FullName, "--server.port=$Port") `
    -RedirectStandardOutput $logFile -RedirectStandardError "$logFile.err" -PassThru -WindowStyle Hidden
Write-Host ("[PID] {0}  日志：{1}" -f $process.Id, $logFile)

$healthUrl = "http://127.0.0.1:$Port/actuator/health"
$deadline = (Get-Date).AddSeconds($WaitSeconds)
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 2
    if ($process.HasExited) {
        Write-Host '[失败] 进程已退出，最后 40 行日志：' -ForegroundColor Red
        if (Test-Path $logFile) { Get-Content $logFile -Tail 40 }
        exit 1
    }
    try {
        $resp = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 3 -ErrorAction Stop
        if ($resp.status -eq 'UP') {
            Write-Host ("[通过] 健康检查 UP，{0}" -f $healthUrl) -ForegroundColor Green
            exit 0
        }
    } catch { }
}

Write-Host '[失败] 健康检查超时，最后 40 行日志：' -ForegroundColor Red
if (Test-Path $logFile) { Get-Content $logFile -Tail 40 }
exit 1
