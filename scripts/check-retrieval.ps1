# 检索与 RAG 自检（切片 8 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-retrieval.ps1
# 依赖：database/test-fixtures/sample.pdf（由夹具生成脚本产出）

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$FixtureDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'database\test-fixtures')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(90)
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

function Get-Preview {
    param([long]$ProjectId, [string]$Query, [string]$Token, [int]$TopK = 8)
    $encoded = [System.Uri]::EscapeDataString($Query)
    return Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/retrieval/preview?query=$encoded&topK=$TopK" -Token $Token
}

function New-FixtureProject {
    param([long]$UserId, [string]$Name, [string]$FilePath, [string]$Token)
    $project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $Token -Body @{
        name = $Name; description = '切片8检索自检'; researchField = '人工智能'
    }
    $projectId = $project.Body.data.id
    $upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $FilePath -Token $Token
    $fileId = $upload.Body.data.fileId
    $done = Wait-FileStatus -FileId $fileId -Token $Token -Expected 'COMPLETED'
    $paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $Token
    return @{ ProjectId = $projectId; FileId = $fileId; PaperId = $paper.Body.data.id; ProcessStatus = $done.processStatus }
}

Write-Host '==== 检索与 RAG 自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample.pdf'
if (-not (Test-Path $sample)) {
    Write-Host "缺少夹具：$sample" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }

$suffix = Get-Random -Minimum 100000 -Maximum 999999

# --- 1) 项目 A：上传并解析，确认向量任务完成 ---
$projectA = New-FixtureProject -UserId 0 -Name "自检-检索A-$suffix" -FilePath $sample -Token $token
$projectAId = $projectA.ProjectId
$paperAId = $projectA.PaperId
Check '项目 A 文献解析完成' ($projectA.ProcessStatus -eq 'COMPLETED' -and $paperAId) ("projectId={0} paperId={1}" -f $projectAId, $paperAId)

$manual = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectAId/retrieval/embed" -Token $token -Body @{ paperId = $paperAId }
Check '可手动触发向量生成任务' ($manual.Status -eq 200 -and $manual.Body.data.taskType -eq 'EMBEDDING') ("taskId={0}" -f $manual.Body.data.id)

$embedTask = Wait-EmbeddingTask -PaperId $paperAId -Token $token
Check '向量生成任务完成' ($null -ne $embedTask -and $embedTask.status -eq 'COMPLETED') ("status={0}" -f ($embedTask.status))

# --- 2) 用页面文本构造查询，校验返回结构与条数 ---
$page = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperAId/pages/1" -Token $token
$pageText = [string]$page.Body.data.text
$line = ($pageText -split "`n" | Where-Object { $_.Trim().Length -ge 6 } | Select-Object -First 1)
if (-not $line) { $line = $pageText }
$queryText = $line.Trim()
if ($queryText.Length -gt 12) { $queryText = $queryText.Substring(0, 12) }
Check '页面文本可用于构造查询' ($queryText.Length -ge 2) ("query={0}" -f $queryText)

$preview = Get-Preview -ProjectId $projectAId -Query $queryText -Token $token -TopK 3
$items = @($preview.Body.data.items)
$chunkItems = @($items | Where-Object { $_.type -eq 'CHUNK' })
Check '检索返回 200 且模式为双路' ($preview.Status -eq 200 -and $preview.Body.data.mode -eq 'HYBRID' -and $preview.Body.data.vectorReady -eq $true) ("mode={0} vectorReady={1}" -f $preview.Body.data.mode, $preview.Body.data.vectorReady)
Check '单次检索条数不超过 topK' ($items.Count -le 3) ("items={0}" -f $items.Count)
Check 'chunk 命中带 paperId/chunkId/pageNumber/score' (
    $chunkItems.Count -ge 1 -and
    ($chunkItems | Where-Object { -not $_.paperId -or -not $_.chunkId -or -not $_.pageNumber -or $null -eq $_.score }).Count -eq 0
) ("chunks={0}" -f $chunkItems.Count)
Check '返回上下文片段' ($preview.Body.data.context.Length -gt 0) ("contextChars={0}" -f $preview.Body.data.context.Length)

# --- 3) 项目隔离：项目 B 上传同一 PDF，A 的检索结果不得出现 B 的 paperId ---
$projectB = New-FixtureProject -UserId 0 -Name "自检-检索B-$suffix" -FilePath $sample -Token $token
$projectBId = $projectB.ProjectId
$paperBId = $projectB.PaperId
$embedTaskB = Wait-EmbeddingTask -PaperId $paperBId -Token $token
Check '项目 B 向量就绪' ($null -ne $embedTaskB -and $embedTaskB.status -eq 'COMPLETED') ("paperB={0}" -f $paperBId)

$isolated = Get-Preview -ProjectId $projectAId -Query $queryText -Token $token -TopK 20
$leaked = @($isolated.Body.data.items | Where-Object { $_.paperId -eq $paperBId })
Check 'A 项目检索不到 B 项目 chunk' ($isolated.Status -eq 200 -and $leaked.Count -eq 0) ("leaked={0}" -f $leaked.Count)

$reverse = Get-Preview -ProjectId $projectBId -Query $queryText -Token $token -TopK 20
$reverseLeak = @($reverse.Body.data.items | Where-Object { $_.paperId -eq $paperAId })
Check 'B 项目检索不到 A 项目 chunk' ($reverse.Status -eq 200 -and $reverseLeak.Count -eq 0) ("leaked={0}" -f $reverseLeak.Count)

# --- 4) 知识召回：APPROVED 参与、PENDING 不参与 ---
$pending = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectAId/knowledge" -Token $token -Body @{
    title = "检索自检待审核-$suffix"; content = "PENDINGMARK$suffix 这是一条待审核知识"; knowledgeType = 'CONCEPT'; tags = @(); sources = @()
}
$pendingId = $pending.Body.data.id
$approved = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectAId/knowledge" -Token $token -Body @{
    title = "检索自检已通过-$suffix"; content = "APPROVEDMARK$suffix 这是一条已通过知识"; knowledgeType = 'FINDING'; tags = @(); sources = @()
}
$approvedId = $approved.Body.data.id
$approveResult = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$approvedId/approve" -Token $token -Body @{ note = '检索自检' }
Check '自检知识审核通过' ($approveResult.Body.data.reviewStatus -eq 'APPROVED') ("approvedId={0}" -f $approvedId)

$approvedPreview = Get-Preview -ProjectId $projectAId -Query "APPROVEDMARK$suffix" -Token $token -TopK 5
$approvedHit = @($approvedPreview.Body.data.items | Where-Object { $_.knowledgeId -eq $approvedId })
Check 'APPROVED 知识参与召回' ($approvedPreview.Status -eq 200 -and $approvedHit.Count -eq 1 -and $approvedHit[0].type -eq 'KNOWLEDGE') ("hits={0}" -f $approvedHit.Count)

$pendingPreview = Get-Preview -ProjectId $projectAId -Query "PENDINGMARK$suffix" -Token $token -TopK 5
$pendingHit = @($pendingPreview.Body.data.items | Where-Object { $_.knowledgeId -eq $pendingId })
Check 'PENDING 知识不参与召回' ($pendingPreview.Status -eq 200 -and $pendingHit.Count -eq 0) ("hits={0}" -f $pendingHit.Count)

# --- 5) 无向量项目自动降级，不报 500 ---
$emptyProject = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = "自检-检索空-$suffix"; description = '无文献项目'; researchField = '人工智能' }
$emptyId = $emptyProject.Body.data.id
$degraded = Get-Preview -ProjectId $emptyId -Query $queryText -Token $token -TopK 5
Check '无 Embedding 自动降级为关键词' (
    $degraded.Status -eq 200 -and $degraded.Body.data.degraded -eq $true -and
    $degraded.Body.data.mode -eq 'KEYWORD_ONLY' -and $degraded.Body.data.vectorReady -eq $false
) ("mode={0} degraded={1}" -f $degraded.Body.data.mode, $degraded.Body.data.degraded)

# --- 6) 参数与越权 ---
$blank = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectAId/retrieval/preview?query=&topK=5" -Token $token
Check '空检索词返回 40000' ($blank.Status -eq 400 -and $blank.Body.code -eq 40000) ("status={0}" -f $blank.Status)

$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{
    email = "retrieval$suffix@research.local"; password = 'Other@123456'; displayName = '检索越权测试'
}
$otherToken = $other.Body.data.accessToken
$forbidden = Get-Preview -ProjectId $projectAId -Query $queryText -Token $otherToken -TopK 5
Check '他人检索被拒 40300' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0}" -f $forbidden.Status)

# --- 7) 性能基线 ---
$elapsed = @()
for ($i = 0; $i -lt 5; $i++) {
    $run = Get-Preview -ProjectId $projectAId -Query $queryText -Token $token -TopK 8
    $elapsed += [int]$run.Body.data.elapsedMs
}
$avg = [math]::Round(($elapsed | Measure-Object -Average).Average, 1)
$max = ($elapsed | Measure-Object -Maximum).Maximum
Write-Host ("  基线  单次检索 5 次：avg={0}ms max={1}ms" -f $avg, $max) -ForegroundColor Cyan

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
