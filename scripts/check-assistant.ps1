# AI 对话、Agent 与引用自检（切片 9 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-assistant.ps1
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

function Receive-Sse {
    param([long]$RunId, [string]$Token, [int]$TimeoutSec = 90)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Get, "$BaseUrl/api/v1/agent/runs/$RunId/events")
    $request.Headers.Add('Authorization', "Bearer $Token")
    $request.Headers.Accept.ParseAdd('text/event-stream')
    $response = $client.SendAsync($request, [System.Net.Http.HttpCompletionOption]::ResponseHeadersRead).Result
    if ([int]$response.StatusCode -ne 200) {
        return @{ Status = [int]$response.StatusCode; Events = @(); Content = '' }
    }
    $stream = $response.Content.ReadAsStreamAsync().Result
    $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)
    $events = New-Object System.Collections.ArrayList
    $content = ''
    $eventName = ''
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $line = $reader.ReadLine()
        if ($null -eq $line) { break }
        if ($line.StartsWith('event:')) {
            $eventName = $line.Substring(6).Trim()
        } elseif ($line.StartsWith('data:')) {
            $data = $line.Substring(5).Trim()
            [void]$events.Add($eventName)
            if ($eventName -eq 'content_delta') {
                try { $content += ($data | ConvertFrom-Json).delta } catch { }
            }
            if ($eventName -eq 'run_completed' -or $eventName -eq 'run_failed') { break }
        }
    }
    try { $reader.Dispose() } catch { }
    return @{ Status = 200; Events = $events; Content = $content }
}

Write-Host '==== AI 对话 / Agent / 引用自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample.pdf'
if (-not (Test-Path $sample)) {
    Write-Host "缺少夹具：$sample" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }
$suffix = Get-Random -Minimum 100000 -Maximum 999999

# --- 1) 准备项目与文献 ---
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{
    name = "自检-对话-$suffix"; description = '切片9自检'; researchField = '人工智能'
}
$projectId = $project.Body.data.id
$upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token
$fileId = $upload.Body.data.fileId
$null = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
$paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
$paperId = $paper.Body.data.id
$null = Wait-EmbeddingTask -PaperId $paperId -Token $token
Check '准备项目与文献' ($projectId -and $paperId) ("projectId={0} paperId={1}" -f $projectId, $paperId)

# --- 2) 新建会话并提问，验证流式返回与引用 ---
$conversation = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{ projectId = $projectId }
$conversationId = $conversation.Body.data.id
Check '新建会话' ($conversation.Status -eq 200 -and $conversationId) ("conversationId={0}" -f $conversationId)

$send = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '请总结 Abstract 的核心研究内容' }
$runId = $send.Body.data.runId
$assistantMessageId = $send.Body.data.assistantMessageId
Check '发送消息立即返回 runId' ($send.Status -eq 200 -and $runId -and $assistantMessageId) ("runId={0}" -f $runId)

$sse = Receive-Sse -RunId $runId -Token $token
Check 'SSE 推送内容增量' (($sse.Events -contains 'content_delta') -and $sse.Content.Length -gt 0) ("events={0} contentChars={1}" -f $sse.Events.Count, $sse.Content.Length)

$detail = Wait-Run -RunId $runId -Token $token
$citations = @($detail.citations)
$toolCalls = @($detail.toolCalls)
Check '运行完成且回答落库' ($detail.status -eq 'COMPLETED' -and $detail.content.Length -gt 0) ("status={0} contentChars={1}" -f $detail.status, $detail.content.Length)
Check '回答带有效引用' ($citations.Count -ge 1 -and ($citations | Where-Object { -not $_.paperId -or -not $_.pageNumber -or -not $_.evidenceText }).Count -eq 0) ("citations={0}" -f $citations.Count)
Check '编造引用被丢弃' (($citations | Where-Object { $_.chunkId -eq 999999 }).Count -eq 0) ("citations={0}" -f $citations.Count)
$toolNames = @($toolCalls | ForEach-Object { $_.toolName })
Check '工具调用留痕（含证据检索）' ($toolCalls.Count -ge 3 -and $toolNames -contains 'search_papers' -and $toolNames -contains 'get_project_context') ("tools={0}" -f ($toolNames -join ','))
Check '引用页码在文献范围内' (($citations | Where-Object { $_.pageNumber -lt 1 -or $_.pageNumber -gt 3 }).Count -eq 0) ("pages={0}" -f (($citations | ForEach-Object { $_.pageNumber }) -join ','))

# --- 3) 重新生成：旧回答 SUPERSEDED，新回答完成 ---
$regen = Send-Json -Method 'POST' -Path "/api/v1/messages/$assistantMessageId/regenerate" -Token $token
$regenRunId = $regen.Body.data.runId
$regenDetail = Wait-Run -RunId $regenRunId -Token $token
$messages = Send-Json -Method 'GET' -Path "/api/v1/conversations/$conversationId/messages?pageNum=1&pageSize=100" -Token $token
$oldMessage = @($messages.Body.data.records | Where-Object { $_.id -eq $assistantMessageId })
Check '重新生成完成' ($regen.Status -eq 200 -and $regenDetail.status -eq 'COMPLETED' -and $regenDetail.messageId -ne $assistantMessageId) ("newMessage={0}" -f $regenDetail.messageId)
Check '旧回答标记 SUPERSEDED' ($oldMessage.Count -eq 1 -and $oldMessage[0].status -eq 'SUPERSEDED') ("status={0}" -f $oldMessage[0].status)

# --- 4) 停止生成：收到首个增量后取消，状态 CANCELLED，已生成内容保留 ---
$cancelled = $false
for ($attempt = 1; $attempt -le 3 -and -not $cancelled; $attempt++) {
    $slow = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '请比较项目文献的研究方法与主要差异' }
    $slowRunId = $slow.Body.data.runId
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Get, "$BaseUrl/api/v1/agent/runs/$slowRunId/events")
    $request.Headers.Add('Authorization', "Bearer $token")
    $request.Headers.Accept.ParseAdd('text/event-stream')
    $response = $client.SendAsync($request, [System.Net.Http.HttpCompletionOption]::ResponseHeadersRead).Result
    $reader = New-Object System.IO.StreamReader($response.Content.ReadAsStreamAsync().Result, [System.Text.Encoding]::UTF8)
    $cancelIssued = $false
    $streamed = ''
    $eventName = ''
    while ($true) {
        try {
            $line = $reader.ReadLine()
        } catch {
            break
        }
        if ($null -eq $line) { break }
        if ($line.StartsWith('event:')) {
            $eventName = $line.Substring(6).Trim()
        } elseif ($line.StartsWith('data:')) {
            $data = $line.Substring(5).Trim()
            if ($eventName -eq 'content_delta' -and -not $cancelIssued) {
                try { $streamed += ($data | ConvertFrom-Json).delta } catch { }
                $cancel = Send-Json -Method 'POST' -Path "/api/v1/agent/runs/$slowRunId/cancel" -Token $token
                if ($cancel.Status -eq 200 -and $cancel.Body.data.status -eq 'CANCELLED') { $cancelIssued = $true }
            }
            if ($eventName -eq 'run_completed' -or $eventName -eq 'run_failed') { break }
        }
    }
    try { $reader.Dispose() } catch { }
    $cancelDetail = Send-Json -Method 'GET' -Path "/api/v1/agent/runs/$slowRunId" -Token $token
    if ($cancelDetail.Body.data.status -eq 'CANCELLED') {
        $preserved = $streamed.Length -gt 0 -and $cancelDetail.Body.data.content.Length -gt 0
        Check '停止生成后状态 CANCELLED 且内容保留' $preserved ("status={0} streamed={1} stored={2}" -f $cancelDetail.Body.data.status, $streamed.Length, $cancelDetail.Body.data.content.Length)
        $cancelled = $true
    }
}
Check '停止生成可复现' $cancelled '3 次内成功取消一次'

# --- 5) 无证据时明确说明资料不足，不编造 ---
$emptyProject = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = "自检-对话空-$suffix"; description = '无文献'; researchField = '人工智能' }
$emptyConversation = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{ projectId = $emptyProject.Body.data.id }
$emptySend = Send-Json -Method 'POST' -Path "/api/v1/conversations/$($emptyConversation.Body.data.id)/messages" -Token $token -Body @{ content = '这个项目的研究结论是什么' }
$emptyDetail = Wait-Run -RunId $emptySend.Body.data.runId -Token $token
Check '无证据时说明资料不足' ($emptyDetail.status -eq 'COMPLETED' -and $emptyDetail.content.Contains('资料不足') -and @($emptyDetail.citations).Count -eq 0) ("status={0} citations={1}" -f $emptyDetail.status, @($emptyDetail.citations).Count)

# --- 6) 写操作需确认：WAITING_USER_CONFIRMATION 后才落库 ---
$pendingBefore = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=1" -Token $token
$writeSend = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '总结 Abstract 并保存为知识' }
$writeRunId = $writeSend.Body.data.runId
$writeDetail = Wait-Run -RunId $writeRunId -Token $token
$pendingAfterRun = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=1" -Token $token
Check '写操作进入等待确认' ($writeDetail.status -eq 'WAITING_USER_CONFIRMATION') ("status={0}" -f $writeDetail.status)
Check '确认前不写入知识' ($pendingAfterRun.Body.data.total -eq $pendingBefore.Body.data.total) ("before={0} after={1}" -f $pendingBefore.Body.data.total, $pendingAfterRun.Body.data.total)

$confirm = Send-Json -Method 'POST' -Path "/api/v1/agent/runs/$writeRunId/confirm" -Token $token
$pendingAfterConfirm = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=1" -Token $token
Check '确认后写入待审核知识' ($confirm.Status -eq 200 -and $confirm.Body.data.knowledgeId -and $pendingAfterConfirm.Body.data.total -eq ($pendingBefore.Body.data.total + 1)) ("knowledgeId={0}" -f $confirm.Body.data.knowledgeId)

# --- 7) 保存回答为知识（显式按钮路径） ---
$saveKnowledge = Send-Json -Method 'POST' -Path "/api/v1/messages/$($detail.messageId)/save-knowledge" -Token $token -Body @{ title = "对话自检-$suffix"; knowledgeType = 'FINDING' }
$savedSources = @($saveKnowledge.Body.data.sources)
Check '回答可保存为待审核知识' ($saveKnowledge.Status -eq 200 -and $saveKnowledge.Body.data.reviewStatus -eq 'PENDING' -and $savedSources.Count -ge 1) ("knowledgeId={0} sources={1}" -f $saveKnowledge.Body.data.id, $savedSources.Count)

# --- 8) 断线恢复：重连重放事件并拿到完整内容 ---
$replay = Receive-Sse -RunId $runId -Token $token
Check '断线重连可重放内容' (($replay.Events -contains 'content_delta') -and $replay.Content.Length -gt 0) ("events={0} contentChars={1}" -f $replay.Events.Count, $replay.Content.Length)

# --- 9) 越权与参数校验 ---
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "chat$suffix@research.local"; password = 'Other@123456'; displayName = '对话越权测试' }
$otherToken = $other.Body.data.accessToken
$forbiddenConversation = Send-Json -Method 'GET' -Path "/api/v1/conversations/$conversationId" -Token $otherToken
Check '他人读取会话被拒 40300' ($forbiddenConversation.Status -eq 403 -and $forbiddenConversation.Body.code -eq 40300) ("status={0}" -f $forbiddenConversation.Status)
$forbiddenRun = Send-Json -Method 'GET' -Path "/api/v1/agent/runs/$runId" -Token $otherToken
Check '他人读取运行被拒 40300' ($forbiddenRun.Status -eq 403 -and $forbiddenRun.Body.code -eq 40300) ("status={0}" -f $forbiddenRun.Status)
$blank = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '' }
Check '空消息返回 40001' ($blank.Status -eq 400 -and $blank.Body.code -eq 40001) ("status={0} code={1}" -f $blank.Status, $blank.Body.code)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
