# GROBID 本地启动脚本（dev）
# 功能：校验 Docker 可用 -> 启动 deploy/grobid/docker-compose.yml 容器 -> 轮询 /api/isalive
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-grobid.ps1
param(
    [string]$BaseUrl = 'http://127.0.0.1:8070',
    [int]$WaitSeconds = 180
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$composeDir = Join-Path $repoRoot 'deploy\grobid'

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Host '[失败] 未找到 docker 命令，请先安装并启动 Docker Desktop' -ForegroundColor Red
    exit 1
}
try {
    docker info *> $null
    if ($LASTEXITCODE -ne 0) { throw 'docker daemon 未运行' }
} catch {
    Write-Host '[失败] Docker 引擎未运行，请先启动 Docker Desktop' -ForegroundColor Red
    exit 1
}

$useStandalone = [bool](Get-Command docker-compose -ErrorAction SilentlyContinue)
if (-not $useStandalone) {
    Write-Host '[提示] 未找到 docker-compose，尝试使用 docker compose 插件' -ForegroundColor Yellow
}

Push-Location $composeDir
try {
    if ($useStandalone) {
        docker-compose up -d
    } else {
        docker compose up -d
    }
    if ($LASTEXITCODE -ne 0) {
        Write-Host '[失败] 启动 GROBID 容器失败，请检查 Docker 与 deploy/grobid/docker-compose.yml' -ForegroundColor Red
        exit 1
    }
} finally {
    Pop-Location
}

$healthUrl = "$BaseUrl/api/isalive"
$deadline = (Get-Date).AddSeconds($WaitSeconds)
Write-Host "[等待] GROBID 启动中：$healthUrl" -ForegroundColor Cyan
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 3
    try {
        $alive = (Invoke-WebRequest -Uri $healthUrl -UseBasicParsing -TimeoutSec 5 -ErrorAction Stop).Content.Trim().ToLowerInvariant()
        if ($alive -eq 'true') {
            Write-Host "[通过] GROBID 已就绪：$healthUrl" -ForegroundColor Green
            exit 0
        }
    } catch { }
}
Write-Host "[失败] GROBID 在 $WaitSeconds 秒内未就绪，请查看容器日志：docker logs researchos-grobid" -ForegroundColor Red
exit 1
