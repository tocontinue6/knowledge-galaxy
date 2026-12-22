# Zotero 手动增量同步（P1-5）接口自检
# 前置条件：后端以 ZOTERO_DEV_API_KEY_ENABLED=true 且 ZOTERO_API_BASE_URL 指向本地 mock 服务启动
#   node database/test-fixtures/zotero-mock-server.mjs 18089
# 使用 ITEMRS 动态条目：首次导入 6 条批注；触发同步后 mock 增量返回该条目并新增 1 条便签批注。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-zotero-sync.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(60)
$failures = 0

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($null -ne $Body) {
        if ($Body -is [string]) { $json = $Body } else { $json = $Body | ConvertTo-Json -Depth 8 -Compress }
        $request.Content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, 'application/json')
    }
    $response = $client.SendAsync($request).Result
    $text = $response.Content.ReadAsStringAsync().Result
    $parsed = $null
    if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
    return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text }
}

function Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    if ($Passed) { Write-Host ("  PASS  {0}  {1}" -f $Name, $Detail) -ForegroundColor Green }
    else { Write-Host ("  FAIL  {0}  {1}" -f $Name, $Detail) -ForegroundColor Red; $script:failures++ }
}

function Wait-JobTerminal {
    param([long]$JobId, [string]$Token, [int]$TimeoutSec = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/zotero/import-jobs/$JobId`?page=1&pageSize=50" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data) {
            $status = $r.Body.data.job.status
            if ($status -eq 'SUCCEEDED' -or $status -eq 'PARTIAL_SUCCESS' -or $status -eq 'FAILED' -or $status -eq 'CANCELLED') {
                return $r.Body.data
            }
        }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

function Wait-SyncDone {
    param([long]$ConnId, [string]$Token, [string]$PreviousSyncAt, [int]$TimeoutSec = 120)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections' -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data) {
            $conn = @($r.Body.data.connections) | Where-Object { $_.id -eq $ConnId } | Select-Object -First 1
            if ($conn) {
                $syncAtChanged = $conn.lastSyncAt -and ($conn.lastSyncAt -ne $PreviousSyncAt)
                $failed = $conn.lastSyncStatus -eq 'FAILED'
                if ($syncAtChanged -or $failed) {
                    return $conn
                }
            }
        }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

Write-Host '==== Zotero 增量同步自检 ====' -ForegroundColor Cyan

# 1) 准备临时账号、项目与连接
$suffix = Get-Random -Minimum 10000 -Maximum 99999
$register = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "zsyn$suffix@research.local"; password = 'Zsyn@123456'; displayName = 'Zotero同步测试' }
$token = $register.Body.data.accessToken
if (-not $token) { Write-Host '注册临时账号失败' -ForegroundColor Red; exit 2 }
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-Zotero同步'; description = 'P1-5 增量同步自检'; researchField = '人工智能' }
$projectId = $project.Body.data.id
$connect = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/api-key' -Token $token -Body @{ apiKey = 'mock-key-123' }
$connId = $connect.Body.data.id
Check '准备项目与连接' ($projectId -and $connId) ("projectId={0} connId={1}" -f $projectId, $connId)
if (-not $projectId -or -not $connId) { exit 2 }

# 2) 导入 ITEMRS 动态条目（初始 6 条批注）
$itemKey = "ITEMRS$suffix"
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $itemKey + '"],"includeAnnotations":true}')
$detail = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$paperId = @($detail.items)[0].paperId
$before = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
Check '导入条目初始 6 条批注' ($detail.job.status -eq 'SUCCEEDED' -and $paperId -and @($before.Body.data).Count -eq 6) ("status={0} annotations={1}" -f $detail.job.status, @($before.Body.data).Count)

# 3) 首次同步：增量刷新已映射条目并补导入远端新增批注
$sync1 = Send-Json -Method 'POST' -Path "/api/v1/zotero/connections/$connId/sync" -Token $token
Check '发起同步任务' ($sync1.Status -eq 200 -and $sync1.Body.data.taskId) ("taskId={0}" -f $sync1.Body.data.taskId)
$conn1 = Wait-SyncDone -ConnId $connId -Token $token -PreviousSyncAt ''
Check '同步成功并记录同步时间与摘要' ($null -ne $conn1 -and $conn1.lastSyncStatus -eq 'SYNCED' -and $conn1.lastSyncAt -and $conn1.lastSyncMessage -like '*刷新 1 条*') ("status={0} message={1}" -f $conn1.lastSyncStatus, $conn1.lastSyncMessage)
$after = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
$anns = @($after.Body.data)
$newAnn = $anns | Where-Object { $_.comment -eq '远端新增便签' } | Select-Object -First 1
Check '远端新增批注同步进入' ($anns.Count -eq 7 -and $null -ne $newAnn -and $newAnn.source -eq 'ZOTERO' -and $newAnn.annotationType -eq 'NOTE') ("count={0} newType={1} source={2}" -f $anns.Count, $newAnn.annotationType, $newAnn.source)

# 4) 再次同步：游标已推进，无变更不重复新增
$sync2 = Send-Json -Method 'POST' -Path "/api/v1/zotero/connections/$connId/sync" -Token $token
$conn2 = Wait-SyncDone -ConnId $connId -Token $token -PreviousSyncAt $conn1.lastSyncAt
$after2 = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
Check '游标推进后无变更不重复导入' ($sync2.Status -eq 200 -and $null -ne $conn2 -and $conn2.lastSyncStatus -eq 'SYNCED' -and $conn2.lastSyncMessage -like '*刷新 0 条*' -and @($after2.Body.data).Count -eq 7) ("status={0} message={1} count={2}" -f $conn2.lastSyncStatus, $conn2.lastSyncMessage, @($after2.Body.data).Count)

# 5) 越权：他人不能触发该连接的同步
$suffix2 = Get-Random -Minimum 10000 -Maximum 99999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "zsyn$suffix2@research.local"; password = 'Zsyn@123456'; displayName = '越权同步测试' }
$otherToken = $other.Body.data.accessToken
$forbidden = Send-Json -Method 'POST' -Path "/api/v1/zotero/connections/$connId/sync" -Token $otherToken
Check '越权触发同步被拒' ($forbidden.Status -eq 404 -or $forbidden.Status -eq 403) ("status={0} code={1}" -f $forbidden.Status, $forbidden.Body.code)

# 6) 清理：删除测试项目与连接
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token
$null = Send-Json -Method 'DELETE' -Path "/api/v1/zotero/connections/$connId" -Token $token

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
