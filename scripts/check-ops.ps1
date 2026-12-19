# 运维巡检脚本（监控探针）：健康状态、Neo4j 连接、投影状态、事件积压、路由回退、个人记忆与备份产物
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-ops.ps1
# 退出码：0=无 FAIL（可有 WARN），1=存在 FAIL，2=服务未就绪
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$AdminEmail = 'admin@research.local',
    [string]$AdminPassword = 'Admin@123456'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(30)
$root = Split-Path -Parent $PSScriptRoot
$fails = 0
$warns = 0

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 8 -Compress
        $request.Content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, 'application/json')
    }
    try {
        $response = $client.SendAsync($request).Result
        $text = $response.Content.ReadAsStringAsync().Result
        $parsed = $null
        if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
        return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text }
    } catch {
        return @{ Status = 0; Body = $null; Raw = $_.Exception.Message }
    }
}

function Pass { param([string]$Name, [string]$Detail) Write-Host ("  PASS  {0}  {1}" -f $Name, $Detail) -ForegroundColor Green }
function Warn { param([string]$Name, [string]$Detail) Write-Host ("  WARN  {0}  {1}" -f $Name, $Detail) -ForegroundColor Yellow; $script:warns++ }
function Fail { param([string]$Name, [string]$Detail) Write-Host ("  FAIL  {0}  {1}" -f $Name, $Detail) -ForegroundColor Red; $script:fails++ }

Write-Host '==== ResearchOS 运维巡检 ====' -ForegroundColor Cyan

# 1) 健康检查
$health = Send-Json -Method 'GET' -Path '/actuator/health'
if ($health.Status -ne 200 -or -not $health.Body -or $health.Body.status -ne 'UP') {
    Fail '服务健康' ("status={0} body={1}" -f $health.Status, $health.Raw)
    Write-Host '服务未就绪，终止巡检' -ForegroundColor Red
    exit 2
}
Pass '服务健康' 'health=UP'
$neo4jDetail = $null
if ($health.Body.components -and $health.Body.components.neo4j -and $health.Body.components.neo4j.details) {
    $neo4jDetail = $health.Body.components.neo4j.details.neo4j
}
if ($neo4jDetail -eq 'UP') {
    Pass 'Neo4j 连接' ("neo4j=UP latencyMs={0}" -f $health.Body.components.neo4j.details.latencyMs)
} elseif ($neo4jDetail) {
    Warn 'Neo4j 连接' ("neo4j={0}，图查询自动回退 MySQL" -f $neo4jDetail)
} else {
    Warn 'Neo4j 连接' '未返回 neo4j 健康详情（可能未启用或非 dev 环境）'
}

# 2) 管理员登录
$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $AdminEmail; password = $AdminPassword }
if ($login.Status -ne 200 -or $login.Body.code -ne 200) {
    Fail '管理员登录' ("status={0} message={1}" -f $login.Status, $login.Body.message)
    exit 1
}
$token = $login.Body.data.accessToken
Pass '管理员登录' ("userId={0}" -f $login.Body.data.user.id)

# 3) 投影状态
$projects = Send-Json -Method 'GET' -Path '/api/v1/admin/graph-projection/projects?pageSize=100' -Token $token
if ($projects.Status -ne 200 -or $projects.Body.code -ne 200) {
    Fail '投影状态' ("status={0} message={1}" -f $projects.Status, $projects.Body.message)
} else {
    $records = @($projects.Body.data.records)
    $ready = @($records | Where-Object { $_.status -eq 'READY' })
    $pending = ($records | Measure-Object -Property pendingEvents -Sum).Sum
    $failed = ($records | Measure-Object -Property failedEvents -Sum).Sum
    $abnormal = @($records | Where-Object { @('FAILED', 'DEGRADED') -contains $_.status })
    Pass '投影状态' ("total={0} ready={1} pendingEvents={2} failedEvents={3}" -f $records.Count, $ready.Count, $pending, $failed)
    if ($failed -gt 0) { Warn '投影失败事件' ("failedEvents={0}，请查看 /admin/graph-projection/events" -f $failed) }
    if ($abnormal.Count -gt 0) {
        Warn '异常项目' (($abnormal | ForEach-Object { "project=$($_.projectId):$($_.status)" }) -join ', ')
    }
}

# 4) 死信事件
$dead = Send-Json -Method 'GET' -Path '/api/v1/admin/graph-projection/events?status=DEAD&pageSize=1' -Token $token
if ($dead.Status -eq 200 -and $dead.Body.code -eq 200) {
    $deadTotal = $dead.Body.data.total
    if ($deadTotal -eq 0) { Pass '死信事件' 'DEAD=0' } else { Warn '死信事件' ("DEAD={0}，请在管理后台查看并重放" -f $deadTotal) }
} else {
    Fail '死信事件' ("status={0}" -f $dead.Status)
}

# 5) 路由与回退日志
$routes = Send-Json -Method 'GET' -Path '/api/v1/admin/graph-projection/route-logs?pageSize=50' -Token $token
if ($routes.Status -eq 200 -and $routes.Body.code -eq 200) {
    $logs = @($routes.Body.data.records)
    $fallbacks = @($logs | Where-Object { $_.fallback -eq $true })
    $neo4jCount = @($logs | Where-Object { $_.actualEngine -eq 'NEO4J' }).Count
    $mysqlCount = @($logs | Where-Object { $_.actualEngine -eq 'MYSQL' }).Count
    Pass '路由日志' ("latest={0} NEO4J={1} MYSQL={2} fallback={3}" -f $logs.Count, $neo4jCount, $mysqlCount, $fallbacks.Count)
    if ($fallbacks.Count -gt 0) {
        $reasons = ($fallbacks | Group-Object fallbackReason | ForEach-Object { "$($_.Name):$($_.Count)" }) -join ', '
        Warn '回退记录' ("最近 50 条中有 {0} 次回退（{1}）" -f $fallbacks.Count, $reasons)
    }
} else {
    Fail '路由日志' ("status={0}" -f $routes.Status)
}

# 6) 个人记忆
$memories = Send-Json -Method 'GET' -Path '/api/v1/memories' -Token $token
$candidates = Send-Json -Method 'GET' -Path '/api/v1/memories/candidates' -Token $token
if ($memories.Status -eq 200 -and $memories.Body.code -eq 200 -and $candidates.Status -eq 200 -and $candidates.Body.code -eq 200) {
    $active = @($memories.Body.data | Where-Object { $_.status -eq 'ACTIVE' }).Count
    $disabled = @($memories.Body.data | Where-Object { $_.status -eq 'DISABLED' }).Count
    Pass '个人记忆' ("active={0} disabled={1} pendingCandidates={2}" -f $active, $disabled, @($candidates.Body.data).Count)
} else {
    Fail '个人记忆' ("memories={0} candidates={1}" -f $memories.Status, $candidates.Status)
}

# 7) 备份产物
$neo4jBackupDir = Join-Path $root 'deploy\neo4j\backups'
$latestDump = Get-ChildItem -Path $neo4jBackupDir -Filter '*.dump' -File -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if ($latestDump) {
    Pass 'Neo4j 备份' ("{0}（{1} KB，{2:yyyy-MM-dd HH:mm}）" -f $latestDump.Name, [math]::Round($latestDump.Length / 1KB, 1), $latestDump.LastWriteTime)
} else {
    Warn 'Neo4j 备份' 'backups 目录暂无 .dump 文件（Neo4j 为派生数据，可从 MySQL 重建）'
}
$mysqlBackupDir = Join-Path $root 'database\backup\dev'
$latestSql = Get-ChildItem -Path $mysqlBackupDir -File -ErrorAction SilentlyContinue |
    Where-Object { $_.Extension -in '.sql', '.zip' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if ($latestSql) {
    Pass 'MySQL 备份' ("{0}（{1} KB，{2:yyyy-MM-dd HH:mm}）" -f $latestSql.Name, [math]::Round($latestSql.Length / 1KB, 1), $latestSql.LastWriteTime)
} else {
    Warn 'MySQL 备份' 'database/backup/dev 暂无备份，建议执行 scripts/backup-db.ps1'
}

Write-Host ''
Write-Host ("巡检完成：FAIL={0} WARN={1}" -f $fails, $warns) -ForegroundColor Cyan
if ($fails -gt 0) { exit 1 }
exit 0
