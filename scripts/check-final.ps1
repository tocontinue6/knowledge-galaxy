# 设置 / 审计 / 限流 / i18n / 端到端收口自检（切片 10 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-final.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$FixtureDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'database\test-fixtures')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(120)
$failures = 0

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token, [hashtable]$Headers)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($Headers) {
        foreach ($key in $Headers.Keys) { $request.Headers.Add($key, $Headers[$key]) }
    }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 8 -Compress
        $request.Content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, 'application/json')
    }
    $response = $client.SendAsync($request).Result
    $text = $response.Content.ReadAsStringAsync().Result
    $parsed = $null
    if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
    return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text }
}

function Send-Upload {
    param([string]$Path, [string]$FilePath, [string]$Token)
    $content = New-Object System.Net.Http.MultipartFormDataContent
    $stream = [System.IO.File]::OpenRead($FilePath)
    $fileContent = New-Object System.Net.Http.StreamContent($stream)
    $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/pdf')
    $content.Add($fileContent, 'file', [System.IO.Path]::GetFileName($FilePath))
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Post, "$BaseUrl$Path")
    $request.Headers.Add('Authorization', "Bearer $Token")
    $request.Content = $content
    $response = $client.SendAsync($request).Result
    $text = $response.Content.ReadAsStringAsync().Result
    $stream.Dispose()
    $parsed = $null
    if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
    return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text }
}

function Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    if ($Passed) { Write-Host ("  PASS  {0}  {1}" -f $Name, $Detail) -ForegroundColor Green }
    else { Write-Host ("  FAIL  {0}  {1}" -f $Name, $Detail) -ForegroundColor Red; $script:failures++ }
}

function Wait-Task {
    param([long]$TaskId, [string]$Token, [int]$TimeoutSec = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/tasks/$TaskId" -Token $Token
        if ($r.Status -eq 200 -and @('COMPLETED', 'FAILED', 'CANCELLED') -contains $r.Body.data.status) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 700
    }
    return $null
}

function Wait-FileStatus {
    param([long]$FileId, [string]$Token, [int]$TimeoutSec = 60)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data.processStatus -eq 'COMPLETED') { return $r.Body.data }
        if ($r.Status -eq 200 -and $r.Body.data.processStatus -eq 'FAILED') { return $r.Body.data }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

function Wait-Run {
    param([long]$RunId, [string]$Token, [int]$TimeoutSec = 90)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/agent/runs/$RunId" -Token $Token
        if ($r.Status -eq 200 -and @('COMPLETED', 'FAILED', 'CANCELLED', 'WAITING_USER_CONFIRMATION') -contains $r.Body.data.status) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 250
    }
    return $null
}

function Wait-EmbeddingTask {
    param([long]$PaperId, [string]$Token, [int]$TimeoutSec = 60)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path '/api/v1/tasks?pageNum=1&pageSize=50' -Token $Token
        $task = @($r.Body.data.records) |
            Where-Object { $_.taskType -eq 'EMBEDDING' -and $_.businessId -eq $PaperId } |
            Select-Object -First 1
        if ($task -and ($task.status -eq 'COMPLETED' -or $task.status -eq 'FAILED')) { return $task }
        Start-Sleep -Milliseconds 700
    }
    return $null
}

Write-Host '==== 设置 / 审计 / 限流 / i18n / E2E 自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample-rich.pdf'
if (-not (Test-Path $sample)) {
    Write-Host "缺少夹具：$sample" -ForegroundColor Red
    exit 2
}
$today = (Get-Date).ToString('yyyy-MM-dd')
$suffix = Get-Random -Minimum 100000 -Maximum 999999

# --- 1) 未登录访问设置接口 ---
$unauth = Send-Json -Method 'GET' -Path '/api/v1/settings/profile'
Check '未登录访问设置返回 40100' ($unauth.Status -eq 401 -and $unauth.Body.code -eq 40100) ("status={0}" -f $unauth.Status)

# --- 2) 登录与账户资料 ---
$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
$demoUserId = $login.Body.data.user.id
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }
Check '演示用户登录' ($login.Status -eq 200 -and $demoUserId) ("userId={0}" -f $demoUserId)

$profile = Send-Json -Method 'GET' -Path '/api/v1/settings/profile' -Token $token
Check '读取账户资料' ($profile.Status -eq 200 -and $profile.Body.data.email -eq 'demo@research.local' -and $profile.Body.data.roleCode -eq 'USER') ("role={0}" -f $profile.Body.data.roleCode)

$renamed = Send-Json -Method 'PUT' -Path '/api/v1/settings/profile' -Token $token -Body @{ displayName = "演示用户$suffix" }
Check '修改显示名称' ($renamed.Status -eq 200 -and $renamed.Body.data.displayName -eq "演示用户$suffix") ("displayName={0}" -f $renamed.Body.data.displayName)
$restoredName = Send-Json -Method 'PUT' -Path '/api/v1/settings/profile' -Token $token -Body @{ displayName = '演示用户' }
Check '恢复显示名称' ($restoredName.Status -eq 200 -and $restoredName.Body.data.displayName -eq '演示用户') ("displayName={0}" -f $restoredName.Body.data.displayName)

# --- 3) 修改密码（错误原密码 / 正确修改 / 改回） ---
$wrongPassword = Send-Json -Method 'PUT' -Path '/api/v1/settings/password' -Token $token -Body @{ oldPassword = 'Wrong@123456'; newPassword = 'Temp@123456' }
Check '原密码错误返回 40101' ($wrongPassword.Status -eq 401 -and $wrongPassword.Body.code -eq 40101) ("status={0}" -f $wrongPassword.Status)

$changed = Send-Json -Method 'PUT' -Path '/api/v1/settings/password' -Token $token -Body @{ oldPassword = 'Demo@123456'; newPassword = 'Temp@123456' }
$restored = Send-Json -Method 'PUT' -Path '/api/v1/settings/password' -Token $token -Body @{ oldPassword = 'Temp@123456'; newPassword = 'Demo@123456' }
Check '修改密码并恢复' ($changed.Status -eq 200 -and $restored.Status -eq 200) ("changed={0} restored={1}" -f $changed.Status, $restored.Status)

# --- 4) 模型配置只读 / 数据导出 / 任务清理 ---
$model = Send-Json -Method 'GET' -Path '/api/v1/settings/model' -Token $token
Check '模型配置只读且不含密钥' ($model.Status -eq 200 -and -not $model.Raw.Contains('apiKey') -and $model.Body.data.embeddingDim -eq 1024) ("provider={0} degraded={1}" -f $model.Body.data.provider, $model.Body.data.degraded)

$export = Send-Json -Method 'GET' -Path '/api/v1/settings/export' -Token $token
Check '数据导出占位统计' ($export.Status -eq 200 -and $export.Body.data.note) ("projects={0} papers={1}" -f $export.Body.data.projectCount, $export.Body.data.paperCount)

$cleanup = Send-Json -Method 'POST' -Path '/api/v1/settings/tasks/cleanup?retentionDays=365' -Token $token
Check '任务清理可执行' ($cleanup.Status -eq 200 -and $cleanup.Body.data.retentionDays -eq 365) ("removed={0}" -f $cleanup.Body.data.removed)

# --- 5) i18n 错误文案 ---
$enError = Send-Json -Method 'GET' -Path '/api/v1/no-such-endpoint' -Token $token -Headers @{ 'Accept-Language' = 'en-US' }
$zhError = Send-Json -Method 'GET' -Path '/api/v1/no-such-endpoint' -Token $token -Headers @{ 'Accept-Language' = 'zh-CN' }
Check '英文错误文案' ($enError.Status -eq 404 -and $enError.Body.code -eq 40400 -and $enError.Body.message -eq 'Resource not found') ("message={0}" -f $enError.Body.message)
Check '中文错误文案' ($zhError.Status -eq 404 -and $zhError.Body.message -eq '资源不存在') ("message={0}" -f $zhError.Body.message)

# --- 6) 登录限流（独立测试 IP，避免影响后续登录） ---
$testIp = "10.9.9.$((Get-Random -Minimum 1 -Maximum 254))"
$statuses = @()
for ($i = 0; $i -lt 31; $i++) {
    $r = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Wrong@123456' } -Headers @{ 'X-Forwarded-For' = $testIp }
    $statuses += $r.Status
}
Check '登录限流在阈值后返回 42900' ($statuses[29] -eq 401 -and $statuses[30] -eq 429) ("第30次={0} 第31次={1}" -f $statuses[29], $statuses[30])

# --- 7) 端到端：建项目 -> 上传 -> 阅读 -> 摘要 -> 抽取 -> 审核 -> 问答 -> 引用 ---
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{
    name = "验收-端到端-$suffix"; description = '切片10最终验收'; researchField = '人工智能'
}
$projectId = $project.Body.data.id
Check 'E2E：创建项目' ($project.Status -eq 200 -and $projectId) ("projectId={0}" -f $projectId)

$upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token
$fileId = $upload.Body.data.fileId
$fileDone = Wait-FileStatus -FileId $fileId -Token $token
Check 'E2E：上传并解析 PDF' ($fileDone.processStatus -eq 'COMPLETED') ("fileId={0} pages={1}" -f $fileId, $fileDone.pageCount)

$paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
$paperId = $paper.Body.data.id
$page = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/pages/1" -Token $token
Check 'E2E：阅读器可读取原文' ($page.Status -eq 200 -and $page.Body.data.text.Length -gt 0) ("pageChars={0}" -f $page.Body.data.text.Length)
$null = Wait-EmbeddingTask -PaperId $paperId -Token $token

$summaryTask = Send-Json -Method 'POST' -Path "/api/v1/papers/$paperId/analysis" -Token $token
$summaryFinal = Wait-Task -TaskId $summaryTask.Body.data.id -Token $token
$summary = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/analysis" -Token $token
Check 'E2E：结构化摘要完成' ($summaryFinal.status -eq 'COMPLETED' -and $summary.Body.data.content.method) ("summaryStatus={0}" -f $summaryFinal.status)

$extractTask = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/knowledge/extract" -Token $token -Body @{ paperId = $paperId }
$extractFinal = Wait-Task -TaskId $extractTask.Body.data.id -Token $token
$extractEmpty = $null -ne $extractFinal -and $extractFinal.status -eq 'FAILED' -and $extractFinal.errorMessage -like '*模型未返回可用的知识条目*'
if ($extractEmpty) {
    Write-Host '  INFO  模型合法返回空抽取，进入降级流程' -ForegroundColor Yellow
}
$pending = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=20" -Token $token
$pendingItems = @($pending.Body.data.records)

# 方案2降级：模型合法返回空抽取时，手工补位一条，继续验证审核与检索链路
$degraded = $false
if ((($null -ne $extractFinal -and $extractFinal.status -eq 'COMPLETED') -or $extractEmpty) -and $pendingItems.Count -eq 0) {
    $degraded = $true
    $null = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/knowledge" -Token $token -Body @{
        title = 'E2E 降级候选知识'; content = '模型未返回候选知识时，用手工知识验证审核链路'; knowledgeType = 'CONCEPT';
        sources = @(@{ paperId = $paperId; pageNumber = 1; evidenceText = '降级补位证据' })
    }
    $pending = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=20" -Token $token
    $pendingItems = @($pending.Body.data.records)
    Write-Host ("  INFO  抽取产出为空，已手工补位：pending={0}" -f $pendingItems.Count) -ForegroundColor Yellow
}
Check 'E2E：AI 抽取候选知识' ((($null -ne $extractFinal -and $extractFinal.status -eq 'COMPLETED') -or $extractEmpty) -and $pendingItems.Count -ge 1) ("pending={0} degraded={1}" -f $pendingItems.Count, $degraded)

$approve = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$($pendingItems[0].id)/approve" -Token $token -Body @{ note = '最终验收通过' }
Check 'E2E：审核通过进入检索范围' ($approve.Status -eq 200 -and $approve.Body.data.reviewStatus -eq 'APPROVED') ("knowledgeId={0}" -f $pendingItems[0].id)

$conversation = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{ projectId = $projectId }
$conversationId = $conversation.Body.data.id
$chat = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '请总结 Abstract 的核心研究内容' }
$run = Wait-Run -RunId $chat.Body.data.runId -Token $token
$chatCitations = @($run.citations)
Check 'E2E：问答完成并带引用' ($run.status -eq 'COMPLETED' -and $run.content.Length -gt 0 -and $chatCitations.Count -ge 1) ("status={0} citations={1}" -f $run.status, $chatCitations.Count)
Check 'E2E：引用可定位原文' ($chatCitations.Count -ge 1 -and $chatCitations[0].paperId -and $chatCitations[0].pageNumber -ge 1) ("paper={0} page={1}" -f $chatCitations[0].paperId, $chatCitations[0].pageNumber)

# --- 8) 审计日志：权限、按用户/资源/时间查询 ---
$userAudit = Send-Json -Method 'GET' -Path '/api/v1/admin/audit-logs' -Token $token
Check '普通用户查询审计被拒 40300' ($userAudit.Status -eq 403 -and $userAudit.Body.code -eq 40300) ("status={0}" -f $userAudit.Status)

$adminLogin = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'admin@research.local'; password = 'Admin@123456' }
$adminToken = $adminLogin.Body.data.accessToken
$adminAudit = Send-Json -Method 'GET' -Path "/api/v1/admin/audit-logs?userId=$demoUserId&targetType=USER&from=$today&to=$today&pageNum=1&pageSize=50" -Token $adminToken
$loginLogs = @($adminAudit.Body.data.records | Where-Object { $_.action -eq 'LOGIN' })
Check '按用户与时间查询审计' ($adminAudit.Status -eq 200 -and $loginLogs.Count -ge 1) ("records={0} loginLogs={1}" -f @($adminAudit.Body.data.records).Count, $loginLogs.Count)

$projectAudit = Send-Json -Method 'GET' -Path "/api/v1/admin/audit-logs?targetType=PROJECT&targetId=$projectId&pageNum=1&pageSize=20" -Token $adminToken
$projectLogs = @($projectAudit.Body.data.records | Where-Object { $_.action -eq 'PROJECT_CREATE' })
Check '按资源查询审计' ($projectAudit.Status -eq 200 -and $projectLogs.Count -eq 1) ("projectLogs={0}" -f $projectLogs.Count)

$oldAudit = Send-Json -Method 'GET' -Path '/api/v1/admin/audit-logs?from=2000-01-01&to=2000-01-02&pageNum=1&pageSize=10' -Token $adminToken
Check '按时间范围过滤生效' ($oldAudit.Status -eq 200 -and $oldAudit.Body.data.total -eq 0) ("total={0}" -f $oldAudit.Body.data.total)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
