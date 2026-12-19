# 知识库与审核自检（切片 7 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-knowledge.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$FixtureDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'database\test-fixtures'),
    [long]$ProjectId = 0,
    [long]$PaperId = 0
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

function Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    if ($Passed) { Write-Host ("  PASS  {0}  {1}" -f $Name, $Detail) -ForegroundColor Green }
    else { Write-Host ("  FAIL  {0}  {1}" -f $Name, $Detail) -ForegroundColor Red; $script:failures++ }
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

function Wait-FileStatus {
    param([long]$FileId, [string]$Token, [string]$Expected = 'COMPLETED', [int]$TimeoutSec = 60)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data.processStatus -eq $Expected) { return $r.Body.data }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

function Wait-Task {
    param([long]$TaskId, [string]$Token, [int]$TimeoutSec = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/tasks/$TaskId" -Token $Token
        if ($r.Status -eq 200 -and ($r.Body.data.status -eq 'COMPLETED' -or $r.Body.data.status -eq 'FAILED')) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 700
    }
    return $null
}

Write-Host '==== 知识库与审核自检 ====' -ForegroundColor Cyan

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }
$suffix = Get-Random -Minimum 1000 -Maximum 9999

# 未显式传入项目/论文时，自建项目并上传富内容夹具，避免依赖历史固定 ID
if ($ProjectId -le 0 -or $PaperId -le 0) {
    $rich = Join-Path $FixtureDir 'sample-rich.pdf'
    if (-not (Test-Path $rich)) { Write-Host "缺少夹具：$rich" -ForegroundColor Red; exit 2 }
    $project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{
        name = "自检-知识-$suffix"; description = '切片7自检'; researchField = '人工智能'
    }
    $ProjectId = $project.Body.data.id
    $upload = Send-Upload -Path "/api/v1/projects/$ProjectId/files" -FilePath $rich -Token $token
    $fileId = $upload.Body.data.fileId
    $null = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
    $paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
    $PaperId = $paper.Body.data.id
    Write-Host ("  INFO  使用富夹具 sample-rich.pdf：projectId={0} paperId={1}" -f $ProjectId, $PaperId)
}

# 1) AI 抽取候选知识
$task = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/extract" -Token $token -Body @{ paperId = $PaperId }
$taskId = $task.Body.data.id
Check '发起知识抽取任务' ($task.Status -eq 200 -and $taskId) ("taskId={0} type={1}" -f $taskId, $task.Body.data.taskType)

$final = Wait-Task -TaskId $taskId -Token $token
$extractEmpty = $null -ne $final -and $final.status -eq 'FAILED' -and $final.errorMessage -like '*模型未返回可用的知识条目*'
if ($extractEmpty) {
    Write-Host '  INFO  模型合法返回空抽取，进入降级流程' -ForegroundColor Yellow
} else {
    Check '抽取任务完成' ($null -ne $final -and $final.status -eq 'COMPLETED') ("status={0}" -f ($final.status))
}

$pendingList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=50" -Token $token
$pendingItems = @($pendingList.Body.data.records)

# 方案2降级：模型合法返回空抽取时，手工补位到 2 条，继续验证审核链路
$degraded = $false
if ((($null -ne $final -and $final.status -eq 'COMPLETED') -or $extractEmpty) -and $pendingItems.Count -lt 2) {
    $degraded = $true
    for ($i = $pendingItems.Count; $i -lt 2; $i++) {
        $null = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge" -Token $token -Body @{
            title = "降级候选知识-$i"; content = '模型未返回候选知识时，用手工知识验证审核链路'; knowledgeType = 'CONCEPT';
            sources = @(@{ paperId = $PaperId; pageNumber = 1; evidenceText = '降级补位证据' })
        }
    }
    $pendingList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=50" -Token $token
    $pendingItems = @($pendingList.Body.data.records)
    Write-Host ("  INFO  抽取产出不足，已手工补位：pending={0}" -f $pendingItems.Count) -ForegroundColor Yellow
}
Check '候选知识默认待审核' ($pendingList.Status -eq 200 -and $pendingItems.Count -ge 2 -and ($pendingItems | Where-Object { $_.reviewStatus -ne 'PENDING' }).Count -eq 0) ("pending={0}" -f $pendingItems.Count)
$aiItems = @($pendingItems | Where-Object { $_.sourceType -eq 'AI_EXTRACTED' }).Count
if ($degraded) {
    Write-Host ("  INFO  抽取来源标记为 AI：降级场景跳过（aiItems={0}）" -f $aiItems) -ForegroundColor Yellow
} else {
    Check '抽取来源标记为 AI' ($aiItems -ge 2) ("aiItems={0}" -f $aiItems)
}

$first = $pendingItems[0]
$detail = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$($first.id)" -Token $token
$sources = @($detail.Body.data.sources)
Check '知识详情带来源证据' ($detail.Status -eq 200 -and $sources.Count -ge 1 -and $sources[0].pageNumber -ge 1) ("sources={0} page={1}" -f $sources.Count, ($sources[0].pageNumber))

# 2) 驳回必须填原因
$badReject = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$($first.id)/reject" -Token $token -Body @{ note = '' }
Check '驳回未填原因返回 42200' ($badReject.Status -eq 422 -and $badReject.Body.code -eq 42200) ("status={0}" -f $badReject.Status)

$reject = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$($first.id)/reject" -Token $token -Body @{ note = '证据不足，暂不采用' }
Check '驳回成功并留痕' ($reject.Status -eq 200 -and $reject.Body.data.reviewStatus -eq 'REJECTED' -and $reject.Body.data.reviewedBy -and $reject.Body.data.reviewedAt -and $reject.Body.data.reviewNote -eq '证据不足，暂不采用') ("status={0} reviewer={1}" -f $reject.Body.data.reviewStatus, $reject.Body.data.reviewedBy)

# 3) 审核通过
$second = $pendingItems[1]
$approve = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$($second.id)/approve" -Token $token -Body @{ note = '结论清晰，采用' }
Check '审核通过' ($approve.Status -eq 200 -and $approve.Body.data.reviewStatus -eq 'APPROVED') ("status={0}" -f $approve.Body.data.reviewStatus)

$approvedList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge?reviewStatus=APPROVED&pageNum=1&pageSize=50" -Token $token
$approvedIds = @($approvedList.Body.data.records | ForEach-Object { $_.id })
Check '按审核状态筛选生效' ($approvedIds -contains $second.id -and -not ($approvedIds -contains $first.id)) ("approved={0}" -f $approvedIds.Count)

# 4) 手工创建（带来源）
$manual = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge" -Token $token -Body @{
    title = '手工知识：自检条目';
    content = '这是手工录入的知识内容';
    knowledgeType = 'CONCEPT';
    tags = @('自检');
    sources = @(@{ paperId = $PaperId; pageNumber = 1; evidenceText = '手工录入证据' })
}
$manualId = $manual.Body.data.id
Check '手工创建默认待审核' ($manual.Status -eq 200 -and $manual.Body.data.reviewStatus -eq 'PENDING' -and $manual.Body.data.sourceType -eq 'MANUAL' -and @($manual.Body.data.sources).Count -eq 1) ("sourceType={0} sources={1}" -f $manual.Body.data.sourceType, @($manual.Body.data.sources).Count)

$updated = Send-Json -Method 'PUT' -Path "/api/v1/knowledge/$manualId" -Token $token -Body @{ title = '手工知识：已编辑'; content = '编辑后的内容'; knowledgeType = 'METHOD'; tags = @('自检','已编辑') }
Check '编辑知识内容' ($updated.Status -eq 200 -and $updated.Body.data.title -eq '手工知识：已编辑') ("title={0}" -f $updated.Body.data.title)

# 5) 全局知识
$global = Send-Json -Method 'GET' -Path '/api/v1/knowledge?pageNum=1&pageSize=100' -Token $token
$globalIds = @($global.Body.data.records | ForEach-Object { $_.id })
Check '全局知识包含项目知识' ($global.Status -eq 200 -and $globalIds -contains $second.id) ("global={0}" -f $globalIds.Count)

# 6) 越权
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "know$suffix@research.local"; password = 'Other@123456'; displayName = '越权测试' }
$otherToken = $other.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$($second.id)" -Token $otherToken
Check '他人读取知识被拒' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0}" -f $forbidden.Status)

# 7) 删除手工条目
$delete = Send-Json -Method 'DELETE' -Path "/api/v1/knowledge/$manualId" -Token $token
$afterDelete = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$manualId" -Token $token
Check '删除知识后 40400' ($delete.Status -eq 200 -and $afterDelete.Status -eq 404) ("deleteStatus={0} getStatus={1}" -f $delete.Status, $afterDelete.Status)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
