# 统一 AI 助手自检：会话论文绑定、三级筛选、最近会话、旧历史迁移、选区提问与翻译回归
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-unified-assistant.ps1
# 依赖：database/test-fixtures/sample.pdf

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
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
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

function Wait-FileStatus {
    param([long]$FileId, [string]$Token, [string]$Expected, [int]$TimeoutSec = 60)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data.processStatus -eq $Expected) { return $r.Body.data }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

function Wait-Run {
    param([long]$RunId, [string]$Token, [int]$TimeoutSec = 120)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/agent/runs/$RunId" -Token $Token
        if ($r.Status -eq 200 -and @('COMPLETED', 'FAILED', 'CANCELLED', 'WAITING_USER_CONFIRMATION') -contains $r.Body.data.status) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 400
    }
    return $null
}

Write-Host '==== 统一 AI 助手自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample.pdf'
if (-not (Test-Path $sample)) {
    Write-Host "缺少夹具：$sample" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }
$suffix = Get-Random -Minimum 100000 -Maximum 999999

# --- 1) 准备项目、文献与页面原文 ---
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{
    name = "统一助手自检-$suffix"; description = '统一 AI 助手自检'; researchField = '人工智能'
}
$projectId = $project.Body.data.id
$upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token
$fileId = $upload.Body.data.fileId
$null = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
$paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
$paperId = $paper.Body.data.id
$page = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/pages/1" -Token $token
$pageText = [string]$page.Body.data.pageText
if (-not $pageText) { $pageText = 'This paper studies a research method and experimental results.' }
$quote = $pageText.Trim()
if ($quote.Length -gt 120) { $quote = $quote.Substring(0, 120) }
Check '准备项目与文献' ($projectId -and $paperId) ("projectId={0} paperId={1}" -f $projectId, $paperId)

# --- 2) 创建绑定项目的论文会话并校验列表过滤与响应标题 ---
$paperConv = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; title = "论文会话-$suffix"
}
$paperConvId = $paperConv.Body.data.id
Check '创建论文会话返回 paperId/paperTitle' ($paperConv.Status -eq 200 -and $paperConv.Body.data.paperId -eq $paperId -and $paperConv.Body.data.paperTitle) ("conversationId={0}" -f $paperConvId)

$byPaper = Send-Json -Method 'GET' -Path "/api/v1/conversations?paperId=$paperId&pageNum=1&pageSize=50" -Token $token
$paperHits = @($byPaper.Body.data.records | Where-Object { $_.id -eq $paperConvId })
Check '会话列表按 paperId 过滤' ($byPaper.Status -eq 200 -and $paperHits.Count -eq 1) ("hits={0}" -f $paperHits.Count)

$recent = Send-Json -Method 'GET' -Path '/api/v1/conversations/recent' -Token $token
Check '最近会话返回论文会话' ($recent.Status -eq 200 -and $recent.Body.data.conversationId -and $recent.Body.data.paperId) ("recent={0} paperId={1}" -f $recent.Body.data.conversationId, $recent.Body.data.paperId)

# --- 3) 旧阅读器历史迁移：幂等、保留选区上下文 ---
$sourceKey = "reader-local:selftest:$suffix"
$importBody = @{
    paperId = $paperId; projectId = $projectId; sourceKey = $sourceKey; title = '迁移历史'
    messages = @(
        @{ role = 'USER'; content = '这段讲了什么'; context = @{ text = $quote; pageFrom = 1; pageTo = 1 } },
        @{ role = 'ASSISTANT'; content = '历史回答内容' }
    )
}
$import1 = Send-Json -Method 'POST' -Path '/api/v1/conversations/import-reader-history' -Token $token -Body $importBody
$import2 = Send-Json -Method 'POST' -Path '/api/v1/conversations/import-reader-history' -Token $token -Body $importBody
Check '历史迁移首次导入两条' ($import1.Status -eq 200 -and $import1.Body.data.importedCount -eq 2 -and $import1.Body.data.existing -eq $false) ("conversationId={0}" -f $import1.Body.data.conversationId)
Check '历史迁移重复调用幂等' ($import2.Status -eq 200 -and $import2.Body.data.existing -eq $true -and $import2.Body.data.conversationId -eq $import1.Body.data.conversationId) ("conversationId={0}" -f $import2.Body.data.conversationId)
$importMessages = Send-Json -Method 'GET' -Path "/api/v1/conversations/$($import1.Body.data.conversationId)/messages?pageNum=1&pageSize=100" -Token $token
$importedUser = @($importMessages.Body.data.records | Where-Object { $_.role -eq 'USER' })[0]
Check '迁移消息保留选区上下文' ($importMessages.Body.data.total -eq 2 -and $importedUser.context -and $importedUser.context.text -eq $quote -and $importedUser.context.pageFrom -eq 1) ("total={0}" -f $importMessages.Body.data.total)

# --- 4) 项目论文会话带选区提问 ---
$send = Send-Json -Method 'POST' -Path "/api/v1/conversations/$paperConvId/messages" -Token $token -Body @{
    content = '请解释这段选中内容'; selection = @{ text = $quote; pageFrom = 1; pageTo = 1 }
}
$runId = $send.Body.data.runId
$run = Wait-Run -RunId $runId -Token $token
$convMessages = Send-Json -Method 'GET' -Path "/api/v1/conversations/$paperConvId/messages?pageNum=1&pageSize=100" -Token $token
$sentUser = @($convMessages.Body.data.records | Where-Object { $_.role -eq 'USER' })[0]
Check '项目论文选区提问完成并带引用' ($send.Status -eq 200 -and $run.status -eq 'COMPLETED' -and $run.content.Length -gt 0 -and @($run.citations).Count -ge 1) ("status={0} citations={1}" -f $run.status, @($run.citations).Count)
Check '用户消息落库选区上下文' ($sentUser.context -and $sentUser.context.text -eq $quote) ("pageFrom={0}" -f $sentUser.context.pageFrom)

# 项目范围数量类问题：项目概览注入，不返回固定“项目资料不足”
$projectCountAsk = Send-Json -Method 'POST' -Path "/api/v1/conversations/$paperConvId/messages" -Token $token -Body @{
    content = '现在项目有几篇论文'
}
$projectCountRun = Wait-Run -RunId $projectCountAsk.Body.data.runId -Token $token
Check '项目对话可回答项目论文数量' ($projectCountAsk.Status -eq 200 -and $projectCountRun.status -eq 'COMPLETED' -and $projectCountRun.content.Length -gt 0 -and $projectCountRun.content -notmatch '项目资料不足') ("status={0} contentChars={1}" -f $projectCountRun.status, $projectCountRun.content.Length)

$projectPapers = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/papers?pageNum=1&pageSize=100" -Token $token
$projectPaperList = @($projectPapers.Body.data.records)
Check '项目文献列表可供科研助手侧栏展示' ($projectPapers.Status -eq 200 -and $projectPaperList.Count -ge 1 -and @($projectPaperList | Where-Object { $_.paperId -eq $paperId }).Count -eq 1) ("papers={0}" -f $projectPaperList.Count)

# --- 5) 未归属项目论文：独立论文会话与 scope 过滤 ---
$unassignedConv = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{
    paperId = $paperId; title = "独立论文会话-$suffix"
}
$unassignedId = $unassignedConv.Body.data.id
Check '创建未归属项目论文会话' ($unassignedConv.Status -eq 200 -and $unassignedConv.Body.data.projectId -eq $null -and $unassignedConv.Body.data.paperId -eq $paperId) ("conversationId={0}" -f $unassignedId)
$unassignedList = Send-Json -Method 'GET' -Path '/api/v1/conversations?scope=UNASSIGNED_PAPER&pageNum=1&pageSize=100' -Token $token
$unassignedHit = @($unassignedList.Body.data.records | Where-Object { $_.id -eq $unassignedId })
Check 'scope=UNASSIGNED_PAPER 返回独立论文会话' ($unassignedHit.Count -eq 1) ("hits={0}" -f $unassignedHit.Count)

$unassignedSend = Send-Json -Method 'POST' -Path "/api/v1/conversations/$unassignedId/messages" -Token $token -Body @{
    content = '请解释这段选中内容'; selection = @{ text = $quote; pageFrom = 1; pageTo = 1 }
}
$unassignedRun = Wait-Run -RunId $unassignedSend.Body.data.runId -Token $token
Check '独立论文选区提问完成并带引用' ($unassignedSend.Status -eq 200 -and $unassignedRun.status -eq 'COMPLETED' -and $unassignedRun.content.Length -gt 0 -and @($unassignedRun.citations).Count -ge 1) ("status={0} citations={1}" -f $unassignedRun.status, @($unassignedRun.citations).Count)

# --- 6) 通用对话：不绑定项目与论文 ---
$generalConv = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{ title = "通用对话-$suffix" }
$generalId = $generalConv.Body.data.id
$generalList = Send-Json -Method 'GET' -Path '/api/v1/conversations?scope=GENERAL&pageNum=1&pageSize=100' -Token $token
$generalHit = @($generalList.Body.data.records | Where-Object { $_.id -eq $generalId })
Check '通用对话创建并按 scope=GENERAL 返回' ($generalConv.Status -eq 200 -and $generalConv.Body.data.projectId -eq $null -and $generalConv.Body.data.paperId -eq $null -and $generalHit.Count -eq 1) ("conversationId={0}" -f $generalId)

$generalSelection = Send-Json -Method 'POST' -Path "/api/v1/conversations/$generalId/messages" -Token $token -Body @{
    content = '你好'; selection = @{ text = $quote; pageFrom = 1; pageTo = 1 }
}
Check '通用会话拒绝选区上下文' ($generalSelection.Status -eq 400 -and $generalSelection.Body.code -eq 40000) ("code={0}" -f $generalSelection.Body.code)

# 全局对话：不选项目/论文时检索当前用户全部数据，不再返回固定“项目资料不足”
$globalCount = Send-Json -Method 'POST' -Path "/api/v1/conversations/$generalId/messages" -Token $token -Body @{
    content = '现在有几篇论文'
}
$globalCountRun = Wait-Run -RunId $globalCount.Body.data.runId -Token $token
Check '全局对话可回答数量类问题' ($globalCount.Status -eq 200 -and $globalCountRun.status -eq 'COMPLETED' -and $globalCountRun.content.Length -gt 0 -and $globalCountRun.content -notmatch '项目资料不足') ("status={0} contentChars={1}" -f $globalCountRun.status, $globalCountRun.content.Length)

$globalAsk = Send-Json -Method 'POST' -Path "/api/v1/conversations/$generalId/messages" -Token $token -Body @{
    content = "请解释这段内容的含义：$quote"
}
$globalAskRun = Wait-Run -RunId $globalAsk.Body.data.runId -Token $token
Check '全局对话检索全部用户文献并带引用' ($globalAsk.Status -eq 200 -and $globalAskRun.status -eq 'COMPLETED' -and $globalAskRun.content.Length -gt 0 -and @($globalAskRun.citations).Count -ge 1) ("status={0} citations={1}" -f $globalAskRun.status, @($globalAskRun.citations).Count)

# --- 7) 跨用户访问隔离 ---
$otherEmail = "unified$suffix@research.local"
$register = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = $otherEmail; password = 'Unified@123456'; displayName = '隔离测试' }
$otherToken = $register.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/conversations/$paperConvId" -Token $otherToken
Check '跨用户访问会话返回 40300' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("code={0}" -f $forbidden.Body.code)

# --- 8) 翻译回归：/papers/{id}/assist 的 TRANSLATE 保持不变 ---
$translate = Send-Json -Method 'POST' -Path "/api/v1/papers/$paperId/assist" -Token $token -Body @{
    action = 'TRANSLATE'; selectedText = $quote; pageNumber = 1
}
Check '划词翻译接口回归正常' ($translate.Status -eq 200 -and $translate.Body.data.text) ("chars={0}" -f ([string]$translate.Body.data.text).Length)

Write-Host ''
if ($failures -eq 0) {
    Write-Host '全部通过' -ForegroundColor Green
    exit 0
}
Write-Host ("失败 {0} 项" -f $failures) -ForegroundColor Red
exit 1
