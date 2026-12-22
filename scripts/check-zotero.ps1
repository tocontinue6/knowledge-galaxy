# Zotero 集成统一冒烟入口：依次运行 auth / library / import / annotations / sync 五个接口自检
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-zotero.ps1
# 行为：
#   - 默认自动检查并启动本地 Mock Zotero（18089）与后端（8080，Mock 配置）；脚本自行启动的服务结束后停止，
#     并尝试恢复常规配置后端（-NoRestore 可跳过恢复）。
#   - 指定 -SkipStart 时：假定 Mock 与后端（Mock 配置）已在运行，直接执行子脚本。
#   - 若 8080 已被其他后端占用（非本脚本启动），脚本不会强杀，子脚本将按其实际配置运行并报告结果。

param(
    [int]$MockPort = 18089,
    [int]$BackendPort = 8080,
    [switch]$SkipStart,
    [switch]$NoRestore
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$startedMockPid = $null
$startedBackendPid = $null
$failed = 0

function Test-PortListen {
    param([int]$Port)
    $conns = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    return @($conns).Count -gt 0
}

function Wait-Port {
    param([int]$Port, [int]$TimeoutSec)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (Test-PortListen -Port $Port) { return $true }
        Start-Sleep -Milliseconds 500
    }
    return $false
}

function Wait-Health {
    param([int]$Port, [int]$TimeoutSec)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        try {
            $r = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/actuator/health" -TimeoutSec 3 -ErrorAction Stop
            if ($r.status -eq 'UP') { return $true }
        } catch { }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Stop-ProcessQuiet {
    param([int]$ProcessId)
    try { Stop-Process -Id $ProcessId -Force -ErrorAction SilentlyContinue } catch { }
}

function Start-MockService {
    $node = (Get-Command node -ErrorAction Stop).Source
    $proc = Start-Process -FilePath $node `
        -ArgumentList @('database\test-fixtures\zotero-mock-server.mjs', "$MockPort") `
        -WorkingDirectory $repoRoot -WindowStyle Hidden -PassThru
    if (-not (Wait-Port -Port $MockPort -TimeoutSec 20)) {
        Stop-ProcessQuiet -ProcessId $proc.Id
        throw "Mock Zotero 启动失败（端口 $MockPort）"
    }
    return $proc
}

function Start-BackendService {
    param([bool]$Mock)
    $jar = Join-Path $repoRoot 'backend\target\research-os-0.1.0-SNAPSHOT.jar'
    if (-not (Test-Path $jar)) {
        throw "未找到后端构建产物：$jar，请先在 backend 目录执行 mvn -DskipTests package"
    }
    if ($Mock) {
        $env:ZOTERO_API_BASE_URL = "http://127.0.0.1:$MockPort"
        $env:ZOTERO_DEV_API_KEY_ENABLED = 'true'
    } else {
        Remove-Item Env:ZOTERO_API_BASE_URL -ErrorAction SilentlyContinue
        Remove-Item Env:ZOTERO_DEV_API_KEY_ENABLED -ErrorAction SilentlyContinue
    }
    $proc = Start-Process -FilePath 'java' `
        -ArgumentList @('-jar', $jar, "--server.port=$BackendPort") `
        -WorkingDirectory $repoRoot -WindowStyle Hidden -PassThru
    if (-not (Wait-Health -Port $BackendPort -TimeoutSec 150)) {
        Stop-ProcessQuiet -ProcessId $proc.Id
        throw "后端启动失败（端口 $BackendPort）"
    }
    return $proc
}

Write-Host '==== Zotero 集成统一冒烟 ====' -ForegroundColor Cyan
try {
    if (-not $SkipStart) {
        if (-not (Test-PortListen -Port $MockPort)) {
            Write-Host ("启动 Mock Zotero（端口 {0}）..." -f $MockPort)
            $mockProc = Start-MockService
            $startedMockPid = $mockProc.Id
        } else {
            Write-Host ("Mock Zotero 已在端口 {0} 运行" -f $MockPort)
        }
        if (-not (Test-PortListen -Port $BackendPort)) {
            Write-Host ("启动后端（端口 {0}，Mock 配置）..." -f $BackendPort)
            $backendProc = Start-BackendService -Mock $true
            $startedBackendPid = $backendProc.Id
        } else {
            Write-Host ("后端已在端口 {0} 运行（需为 Mock 配置，否则 library 子脚本会失败）" -f $BackendPort) -ForegroundColor Yellow
        }
    } else {
        if (-not (Test-PortListen -Port $MockPort)) { Write-Host ("提示：Mock Zotero 未在端口 {0} 运行" -f $MockPort) -ForegroundColor Yellow }
        if (-not (Test-PortListen -Port $BackendPort)) { throw "后端未在端口 $BackendPort 运行，请先启动或去掉 -SkipStart" }
    }

    $scripts = @(
        @{ Name = 'auth（登录与连接授权）'; File = 'check-zotero-auth.ps1' },
        @{ Name = 'library（文献库浏览）'; File = 'check-zotero-library.ps1' },
        @{ Name = 'import（文献与 PDF 导入）'; File = 'check-zotero-import.ps1' },
        @{ Name = 'annotations（批注导入与只读）'; File = 'check-zotero-annotations.ps1' },
        @{ Name = 'sync（手动增量同步）'; File = 'check-zotero-sync.ps1' }
    )
    $results = @()
    foreach ($item in $scripts) {
        $scriptPath = Join-Path $PSScriptRoot $item.File
        Write-Host ''
        Write-Host ("---- 运行 {0} ----" -f $item.Name) -ForegroundColor Yellow
        & powershell -NoProfile -ExecutionPolicy Bypass -File $scriptPath -BaseUrl "http://127.0.0.1:$BackendPort"
        $code = $LASTEXITCODE
        $results += [pscustomobject]@{ Name = $item.Name; Passed = ($code -eq 0); ExitCode = $code }
    }

    Write-Host ''
    Write-Host '==== 汇总 ====' -ForegroundColor Cyan
    foreach ($r in $results) {
        if ($r.Passed) { Write-Host ("  PASS  {0}" -f $r.Name) -ForegroundColor Green }
        else { Write-Host ("  FAIL  {0}（exit={1}）" -f $r.Name, $r.ExitCode) -ForegroundColor Red }
    }
    $failed = @($results | Where-Object { -not $_.Passed }).Count
} finally {
    if ($startedBackendPid) {
        Stop-ProcessQuiet -ProcessId $startedBackendPid
        Write-Host ("已停止本次启动的 Mock 配置后端（PID {0}）" -f $startedBackendPid)
    }
    if ($startedMockPid) {
        Stop-ProcessQuiet -ProcessId $startedMockPid
        Write-Host ("已停止本次启动的 Mock 服务（PID {0}）" -f $startedMockPid)
    }
    if (-not $NoRestore -and $startedBackendPid) {
        try {
            Start-Sleep -Seconds 2
            if (-not (Test-PortListen -Port $BackendPort)) {
                $normalProc = Start-BackendService -Mock $false
                Write-Host ("已恢复常规配置后端（PID {0}）" -f $normalProc.Id)
            } else {
                Write-Host '端口仍被占用，未恢复常规配置后端，请手动检查'
            }
        } catch {
            Write-Warning ("恢复常规配置后端失败：{0}" -f $_.Exception.Message)
        }
    }
}

if ($failed -eq 0) {
    Write-Host ''
    Write-Host '==== Zotero 集成统一冒烟全部通过 ====' -ForegroundColor Green
    exit 0
}
Write-Host ''
Write-Host ("==== 失败 {0} 项 ====" -f $failed) -ForegroundColor Red
exit 1
