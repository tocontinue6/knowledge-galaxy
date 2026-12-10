# 科研 Agent 全链路自检（S1-S6 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-agent.ps1
# 依赖：database/test-fixtures/sample.pdf；DOCX 夹具在脚本内动态生成
# 覆盖：模型档案/BYOK 与额度分流、术语表、PDF 选区、总结缓存、全文翻译、链接收集、DOCX 段落、越权与参数校验

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$FixtureDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'database\test-fixtures')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
Add-Type -AssemblyName System.IO.Compression.FileSystem

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(180)
$failures = 0

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 10 -Compress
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
    $extension = [System.IO.Path]::GetExtension($FilePath).ToLowerInvariant()
    $mime = if ($extension -eq '.docx') {
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    } else {
        'application/pdf'
    }
    $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse($mime)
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

function Wait-FilePaper {
    param([long]$FileId, [string]$Token, [int]$TimeoutSec = 90)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $file = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($file.Status -eq 200 -and $file.Body.data.processStatus -eq 'COMPLETED') {
            $paper = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId/paper" -Token $Token
            if ($paper.Status -eq 200) { return $paper.Body.data }
        }
        if ($file.Status -eq 200 -and $file.Body.data.processStatus -eq 'FAILED') { return $null }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

function Wait-Task {
    param([long]$TaskId, [string]$Token, [int]$TimeoutSec = 90)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $task = Send-Json -Method 'GET' -Path "/api/v1/tasks/$TaskId" -Token $Token
        if ($task.Status -eq 200 -and @('COMPLETED', 'FAILED', 'CANCELLED') -contains $task.Body.data.status) {
            return $task.Body.data
        }
        Start-Sleep -Milliseconds 500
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
        Start-Sleep -Milliseconds 250
    }
    return $null
}

function New-DocxFixture {
    param([string]$TargetPath)
    $dir = Join-Path ([System.IO.Path]::GetDirectoryName($TargetPath)) ('docx-' + [System.IO.Path]::GetFileNameWithoutExtension($TargetPath))
    if (Test-Path $dir) { Remove-Item -Recurse -Force $dir }
    if (Test-Path $TargetPath) { Remove-Item -Force $TargetPath }
    New-Item -ItemType Directory -Path (Join-Path $dir '_rels') -Force | Out-Null
    New-Item -ItemType Directory -Path (Join-Path $dir 'word') -Force | Out-Null
    $enc = New-Object System.Text.UTF8Encoding($false)
    $contentTypes = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>'
    $rels = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>'
    $document = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>1 Introduction</w:t></w:r></w:p><w:p><w:r><w:t>This paper presents a retrieval augmented generation workflow for scientific reading.</w:t></w:r></w:p><w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>1.1 Method</w:t></w:r></w:p><w:p><w:r><w:t>The method retrieves evidence, restates terms and validates citations before answering.</w:t></w:r></w:p><w:p><w:r><w:t>Experiments on multiple datasets show better answer reliability than the baseline.</w:t></w:r></w:p></w:body></w:document>'
    [IO.File]::WriteAllText((Join-Path $dir '[Content_Types].xml'), $contentTypes, $enc)
    [IO.File]::WriteAllText((Join-Path $dir '_rels\.rels'), $rels, $enc)
    [IO.File]::WriteAllText((Join-Path $dir 'word\document.xml'), $document, $enc)
    [System.IO.Compression.ZipFile]::CreateFromDirectory($dir, $TargetPath)
    return $TargetPath
}

Write-Host '==== 科研 Agent 全链路自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample.pdf'
if (-not (Test-Path $sample)) {
    Write-Host "缺少夹具：$sample" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }
$suffix = Get-Random -Minimum 100000 -Maximum 999999

# --- 1) 准备项目与 PDF 文献 ---
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{
    name = "自检-Agent-$suffix"; description = 'Agent 全链路自检'; researchField = '人工智能'
}
$projectId = $project.Body.data.id
$pdfUpload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token
$pdfFileId = $pdfUpload.Body.data.fileId
$pdfPaper = Wait-FilePaper -FileId $pdfFileId -Token $token
$paperId = $pdfPaper.id
Check '准备项目与 PDF 文献' ($projectId -and $paperId -and $pdfPaper.fileType -eq 'PDF') ("projectId={0} paperId={1}" -f $projectId, $paperId)

# --- 2) 模型档案：CRUD、密钥不回显、连通性、软删除 ---
$profile = Send-Json -Method 'POST' -Path '/api/v1/ai/model-profiles' -Token $token -Body @{
    name = "自检档案-$suffix"; provider = 'mock'; baseUrl = ''; modelName = 'mock-chat'
    apiKey = ''; inputPricePer1k = 0; outputPricePer1k = 0
}
$profileId = $profile.Body.data.id
Check '新建模型档案' ($profile.Status -eq 200 -and $profileId) ("profileId={0}" -f $profileId)
$profileList = Send-Json -Method 'GET' -Path '/api/v1/ai/model-profiles' -Token $token
$profileItem = @($profileList.Body.data | Where-Object { $_.id -eq $profileId })
$leaksKey = $profileList.Raw -match 'apiKeyCipher|"apiKey"'
Check '档案列表不返回密钥' ($profileItem.Count -eq 1 -and -not $leaksKey) ("hasCipherKeys={0}" -f $leaksKey)
$profileTest = Send-Json -Method 'POST' -Path "/api/v1/ai/model-profiles/$profileId/test" -Token $token
Check '模型档案连通性测试' ($profileTest.Status -eq 200 -and $profileTest.Body.data.success) ("latencyMs={0}" -f $profileTest.Body.data.latencyMs)
$profileUpdate = Send-Json -Method 'PUT' -Path "/api/v1/ai/model-profiles/$profileId" -Token $token -Body @{
    name = "自检档案-$suffix"; provider = 'mock'; baseUrl = ''; modelName = 'mock-chat'
    apiKey = ''; inputPricePer1k = 0; outputPricePer1k = 0
}
Check 'apiKey 留空可更新档案' ($profileUpdate.Status -eq 200 -and $profileUpdate.Body.data.id -eq $profileId) ''
$demo = Send-Json -Method 'POST' -Path "/api/v1/ai/model-profiles/$profileId/demo" -Token $token -Body @{ prompt = '请用一句话介绍你自己' }
Check '调用演示返回回答与耗时' ($demo.Status -eq 200 -and $demo.Body.data.answer -and $demo.Body.data.latencyMs -ge 0) ("model={0} latency={1}ms" -f $demo.Body.data.modelName, $demo.Body.data.latencyMs)

# --- 3) BYOK 与平台额度分流 ---
$conversation = Send-Json -Method 'POST' -Path '/api/v1/conversations' -Token $token -Body @{ projectId = $projectId }
$conversationId = $conversation.Body.data.id
$quotaBeforeByok = (Send-Json -Method 'GET' -Path '/api/v1/quota/my' -Token $token).Body.data.remaining
$byokSend = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '请总结 Abstract 的核心内容'; modelProfileId = $profileId }
$byokRun = Wait-Run -RunId $byokSend.Body.data.runId -Token $token
$quotaAfterByok = (Send-Json -Method 'GET' -Path '/api/v1/quota/my' -Token $token).Body.data.remaining
Check 'BYOK 会话完成且标记 BYOK' ($byokRun.status -eq 'COMPLETED' -and $byokRun.usage.billSource -eq 'BYOK') ("billSource={0}" -f $byokRun.usage.billSource)
Check 'BYOK 不扣平台额度' ($quotaBeforeByok -eq $quotaAfterByok) ("before={0} after={1}" -f $quotaBeforeByok, $quotaAfterByok)
$quotaBeforePlatform = $quotaAfterByok
$platformSend = Send-Json -Method 'POST' -Path "/api/v1/conversations/$conversationId/messages" -Token $token -Body @{ content = '请总结 Abstract 的核心内容' }
$platformRun = Wait-Run -RunId $platformSend.Body.data.runId -Token $token
$quotaAfterPlatform = (Send-Json -Method 'GET' -Path '/api/v1/quota/my' -Token $token).Body.data.remaining
Check '平台模型扣减 1 次额度' ($platformRun.usage.billSource -eq 'PLATFORM' -and $quotaAfterPlatform -eq ($quotaBeforePlatform - 1)) ("before={0} after={1}" -f $quotaBeforePlatform, $quotaAfterPlatform)
$profileDelete = Send-Json -Method 'DELETE' -Path "/api/v1/ai/model-profiles/$profileId" -Token $token
$profileListAfter = Send-Json -Method 'GET' -Path '/api/v1/ai/model-profiles' -Token $token
Check '档案软删除后不可见' ($profileDelete.Status -eq 200 -and @($profileListAfter.Body.data | Where-Object { $_.id -eq $profileId }).Count -eq 0) ''

# --- 4) 术语表：CRUD、归一判重、纠正回写 ---
$term = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/glossary" -Token $token -Body @{
    term = '检索增强生成'; aliases = @('RAG'); definition = '先检索证据再生成回答'; domain = '自然语言处理'; status = 'CONFIRMED'
}
$termId = $term.Body.data.id
Check '新建术语' ($term.Status -eq 200 -and $termId) ("termId={0}" -f $termId)
$duplicateTerm = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/glossary" -Token $token -Body @{ term = 'rag' }
Check '术语归一判重返回 42200' ($duplicateTerm.Status -eq 422 -and $duplicateTerm.Body.code -eq 42200) ("code={0}" -f $duplicateTerm.Body.code)
$corrected = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/glossary/$termId/corrections" -Token $token -Body @{ definition = '先检索证据再生成回答并标注引用'; note = '自检纠正' }
Check '纠正回写并标记已确认' ($corrected.Status -eq 200 -and $corrected.Body.data.status -eq 'CONFIRMED') ("status={0}" -f $corrected.Body.data.status)
$termDelete = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId/glossary/$termId" -Token $token
Check '术语软删除' ($termDelete.Status -eq 200) ''

# --- 5) PDF 选区提问：引用来自所选文献 ---
$selectionAsk = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'SELECTION_ASK'
    question = '请解释这段内容'
    selection = @{ pageFrom = 1; pageTo = 1; text = 'abstract'; rects = @() }
}
$selectionRun = Wait-Run -RunId $selectionAsk.Body.data.runId -Token $token
$selectionCitations = @($selectionRun.citations)
Check 'PDF 选区提问完成' ($selectionAsk.Status -eq 200 -and $selectionRun.status -eq 'COMPLETED') ("runId={0}" -f $selectionAsk.Body.data.runId)
$pdfCitationsValid = $selectionCitations.Count -ge 1 -and @($selectionCitations | Where-Object { $_.paperId -ne $paperId -or $_.pageNumber -lt 1 }).Count -eq 0
Check '选区引用来自所选文献且带页码' $pdfCitationsValid ("citations={0}" -f $selectionCitations.Count)

# --- 6) 总结全文：后台任务、产物回写、通知、缓存 ---
$summaryStart = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'SUMMARIZE'
}
$summaryTask = Wait-Task -TaskId $summaryStart.Body.data.taskId -Token $token
$summaryRun = Wait-Run -RunId $summaryStart.Body.data.runId -Token $token
Check '总结任务与运行完成' ($summaryTask.status -eq 'COMPLETED' -and $summaryRun.status -eq 'COMPLETED') ("taskId={0}" -f $summaryStart.Body.data.taskId)
Check '运行详情回写摘要产物' ($summaryRun.artifact.type -eq 'SUMMARY' -and $summaryRun.artifact.id) ("artifactId={0}" -f $summaryRun.artifact.id)
$notifications = Send-Json -Method 'GET' -Path '/api/v1/notifications?unreadOnly=false&pageNum=1&pageSize=50' -Token $token
$summaryNotice = @($notifications.Body.data.records | Where-Object { $_.businessType -eq 'PAPER_SUMMARY' -and $_.businessId -eq $paperId })
Check '总结完成发送站内通知' ($summaryNotice.Count -ge 1) ("notifications={0}" -f $summaryNotice.Count)
$summaryCached = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'SUMMARIZE'
}
Check '同参数重复总结命中缓存' ($summaryCached.Body.data.cached -eq $true -and $summaryCached.Body.data.artifactId -eq $summaryRun.artifact.id) ("artifactId={0}" -f $summaryCached.Body.data.artifactId)

# --- 7) 全文翻译：任务、双语段落、分页上限、缓存、续译拦截 ---
$translateStart = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'TRANSLATE'; targetLang = 'zh-CN'
}
$translateTask = Wait-Task -TaskId $translateStart.Body.data.taskId -Token $token -TimeoutSec 120
$translationId = $translateStart.Body.data.artifactId
$translations = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/translations" -Token $token
$translation = @($translations.Body.data | Where-Object { $_.id -eq $translationId })[0]
$translationOk = $translateTask.status -eq 'COMPLETED' -and $translation.status -eq 'COMPLETED' -and $translation.translatedCount -eq $translation.segmentCount -and $translation.segmentCount -gt 0
Check '翻译任务完成且段落全部译出' $translationOk ("segments={0}" -f $translation.segmentCount)
$segments = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/translations/$translationId/segments?pageNum=1&pageSize=50" -Token $token
$filled = @($segments.Body.data.records | Where-Object { $_.targetText }).Count
Check '双语段落可分页且译文非空' ($segments.Status -eq 200 -and $segments.Body.data.records.Count -gt 0 -and $filled -eq $segments.Body.data.records.Count) ("records={0}" -f $segments.Body.data.records.Count)
$clamped = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/translations/$translationId/segments?pageNum=1&pageSize=500" -Token $token
Check '段落分页单页上限 200' ($clamped.Body.data.pageSize -eq 200) ("pageSize={0}" -f $clamped.Body.data.pageSize)
$translateCached = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'TRANSLATE'; targetLang = 'zh-CN'
}
Check '同参数重复翻译命中缓存' ($translateCached.Body.data.cached -eq $true -and $translateCached.Body.data.artifactId -eq $translationId) ''
$resumeCompleted = Send-Json -Method 'POST' -Path "/api/v1/papers/$paperId/translations/$translationId/resume" -Token $token -Body @{}
Check '已完成译文续译返回 40900' ($resumeCompleted.Status -eq 409 -and $resumeCompleted.Body.code -eq 40900) ("code={0}" -f $resumeCompleted.Body.code)

# --- 8) 收集链接：任务完成、重复收集不新增 ---
$linksStart = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'COLLECT_LINKS'
}
$linksTask = Wait-Task -TaskId $linksStart.Body.data.taskId -Token $token
$linksFirst = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/links?pageNum=1&pageSize=100" -Token $token
$linksAgain = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'COLLECT_LINKS'
}
$null = Wait-Task -TaskId $linksAgain.Body.data.taskId -Token $token
$linksSecond = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/links?pageNum=1&pageSize=100" -Token $token
Check '链接收集任务完成' ($linksTask.status -eq 'COMPLETED') ("total={0}" -f $linksFirst.Body.data.total)
Check '重复收集不产生重复链接' ($linksSecond.Body.data.total -eq $linksFirst.Body.data.total) ("before={0} after={1}" -f $linksFirst.Body.data.total, $linksSecond.Body.data.total)

# --- 9) DOCX：上传解析、标题路径、段落级选区与引用 ---
$docxPath = New-DocxFixture -TargetPath (Join-Path $env:TEMP "agent-docx-$suffix.docx")
$docxUpload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $docxPath -Token $token
$docxFileId = $docxUpload.Body.data.fileId
$docxPaper = Wait-FilePaper -FileId $docxFileId -Token $token
Check 'DOCX 上传并解析完成' ($docxPaper -and $docxPaper.fileType -eq 'DOCX' -and $docxPaper.pageCount -eq 1) ("paperId={0}" -f $docxPaper.id)
$paragraphs = Send-Json -Method 'GET' -Path "/api/v1/papers/$($docxPaper.id)/paragraphs" -Token $token
$paragraphList = @($paragraphs.Body.data)
$withPath = @($paragraphList | Where-Object { $_.headingPath }).Count
Check 'DOCX 段落与标题路径可读' ($paragraphList.Count -ge 4 -and $withPath -ge 2) ("paragraphs={0} headingPaths={1}" -f $paragraphList.Count, $withPath)
$targetParagraph = @($paragraphList | Where-Object { $_.index -eq 2 })[0]
$docxAsk = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $docxPaper.id; action = 'SELECTION_ASK'; question = '这段说明了什么'
    selection = @{
        text = $targetParagraph.text; paragraphIndex = 2; charOffset = 0
        titlePath = $targetParagraph.headingPath; rects = @()
    }
}
$docxRun = Wait-Run -RunId $docxAsk.Body.data.runId -Token $token
$docxCitations = @($docxRun.citations)
Check 'DOCX 段落选区提问完成' ($docxAsk.Status -eq 200 -and $docxRun.status -eq 'COMPLETED') ("runId={0}" -f $docxAsk.Body.data.runId)
$docxCitationsValid = $docxCitations.Count -ge 1 -and @($docxCitations | Where-Object { $_.paperId -ne $docxPaper.id -or $null -eq $_.paragraphIndex }).Count -eq 0
Check 'DOCX 引用来自所选文献且带段落号' $docxCitationsValid ("citations={0}" -f $docxCitations.Count)

# --- 10) 用量预估契约 ---
$estimate = Send-Json -Method 'POST' -Path '/api/v1/agent/usage/estimate' -Token $token -Body @{
    action = 'SUMMARIZE'; paperId = $paperId
}
$estimateOk = $estimate.Status -eq 200 -and $null -ne $estimate.Body.data.estimatedPromptTokens -and $null -ne $estimate.Body.data.estimatedCompletionTokens -and $null -ne $estimate.Body.data.thresholdTokens -and $null -ne $estimate.Body.data.billSource
Check '用量预估返回完整契约' $estimateOk ("promptTokens={0} requiresConfirm={1}" -f $estimate.Body.data.estimatedPromptTokens, $estimate.Body.data.requiresConfirm)

# --- 11) 越权与参数校验 ---
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{
    email = "agent$suffix@research.local"; password = 'Other@123456'; displayName = 'Agent 越权测试'
}
$otherToken = $other.Body.data.accessToken
$forbiddenDocument = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $otherToken -Body @{
    projectId = $projectId; paperId = $paperId; action = 'SUMMARIZE'
}
Check '他人项目发起文档动作被拒 40300' ($forbiddenDocument.Status -eq 403 -and $forbiddenDocument.Body.code -eq 40300) ("status={0}" -f $forbiddenDocument.Status)
$forbiddenParagraphs = Send-Json -Method 'GET' -Path "/api/v1/papers/$($docxPaper.id)/paragraphs" -Token $otherToken
Check '他人读取段落被拒 40300' ($forbiddenParagraphs.Status -eq 403 -and $forbiddenParagraphs.Body.code -eq 40300) ''
$forbiddenSegments = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/translations/$translationId/segments?pageNum=1&pageSize=10" -Token $otherToken
Check '他人读取译文段落被拒 40300' ($forbiddenSegments.Status -eq 403 -and $forbiddenSegments.Body.code -eq 40300) ''
$blankSelection = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'SELECTION_ASK'
    selection = @{ pageFrom = 1; text = '   '; rects = @() }
}
Check '空选区返回 40001' ($blankSelection.Status -eq 400 -and $blankSelection.Body.code -eq 40001) ''
$badParagraph = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $docxPaper.id; action = 'SELECTION_ASK'
    selection = @{ text = '测试'; paragraphIndex = 0; rects = @() }
}
Check '非法段落序号返回 40001' ($badParagraph.Status -eq 400 -and $badParagraph.Body.code -eq 40001) ''
$unknownAction = Send-Json -Method 'POST' -Path '/api/v1/agent/document-actions' -Token $token -Body @{
    projectId = $projectId; paperId = $paperId; action = 'UNKNOWN'
}
Check '未知文档动作返回 40001' ($unknownAction.Status -eq 400 -and $unknownAction.Body.code -eq 40001) ''

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
