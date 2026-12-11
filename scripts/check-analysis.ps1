# 文献智能分析自检（切片 6 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-analysis.ps1
# 未传 -PaperIdA/-PaperIdB 时自动建项目并上传 sample-rich.pdf 与 sample.pdf

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$FixtureDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'database\test-fixtures'),
    [long]$PaperIdA = 0,
    [long]$PaperIdB = 0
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
        $json = $Body | ConvertTo-Json -Depth 6 -Compress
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

function Wait-Task {
    param([long]$TaskId, [string]$Token, [int]$TimeoutSec = 60)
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

function Wait-EmbeddingTask {
    param([long]$PaperId, [string]$Token, [int]$TimeoutSec = 90)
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

Write-Host '==== 文献智能分析自检 ====' -ForegroundColor Cyan

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }
$suffix = Get-Random -Minimum 10000 -Maximum 99999

# 未显式传入论文时，自建项目并上传两篇夹具，避免依赖历史固定 ID
if ($PaperIdA -le 0 -or $PaperIdB -le 0) {
    $rich = Join-Path $FixtureDir 'sample-rich.pdf'
    $basic = Join-Path $FixtureDir 'sample.pdf'
    if (-not (Test-Path $rich) -or -not (Test-Path $basic)) {
        Write-Host "缺少夹具：$FixtureDir" -ForegroundColor Red
        exit 2
    }
    $project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{
        name = "自检-分析-$suffix"; description = '切片6自检'; researchField = '人工智能'
    }
    $projectId = $project.Body.data.id
    $uploadA = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $rich -Token $token
    $fileA = $uploadA.Body.data.fileId
    $null = Wait-FileStatus -FileId $fileA -Token $token -Expected 'COMPLETED'
    $paperA = Send-Json -Method 'GET' -Path "/api/v1/files/$fileA/paper" -Token $token
    $PaperIdA = $paperA.Body.data.id
    $uploadB = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $basic -Token $token
    $fileB = $uploadB.Body.data.fileId
    $null = Wait-FileStatus -FileId $fileB -Token $token -Expected 'COMPLETED'
    $paperB = Send-Json -Method 'GET' -Path "/api/v1/files/$fileB/paper" -Token $token
    $PaperIdB = $paperB.Body.data.id
    $null = Wait-EmbeddingTask -PaperId $PaperIdA -Token $token
    $null = Wait-EmbeddingTask -PaperId $PaperIdB -Token $token
    Write-Host ("  INFO  自建分析项目：projectId={0} paperA={1} paperB={2}" -f $projectId, $PaperIdA, $PaperIdB)
}
if ($PaperIdA -eq $PaperIdB) {
    Write-Host '两篇文献被识别为同一篇，无法比较；请显式传入 -PaperIdA/-PaperIdB' -ForegroundColor Red
    exit 2
}

$before = Send-Json -Method 'GET' -Path "/api/v1/papers/$PaperIdA/analysis" -Token $token
# 幂等处理：演示文献可能已生成过摘要，此时以当前版本为基线继续验证递增
$baseVersion = 0
if ($before.Status -eq 200) {
    $baseVersion = [int]$before.Body.data.version
    Write-Host ("  INFO  文献 {0} 已有摘要版本 {1}，跳过『未生成时 404』检查" -f $PaperIdA, $baseVersion) -ForegroundColor Yellow
} else {
    Check '未生成摘要时返回 40400' ($before.Status -eq 404 -and $before.Body.code -eq 40400) ("status={0}" -f $before.Status)
}

# 1) 发起摘要并等待完成
$task = Send-Json -Method 'POST' -Path "/api/v1/papers/$PaperIdA/analysis" -Token $token
$taskId = $task.Body.data.id
Check '发起摘要任务' ($task.Status -eq 200 -and $taskId) ("taskId={0} status={1}" -f $taskId, $task.Body.data.status)

$final = Wait-Task -TaskId $taskId -Token $token
Check '摘要任务执行完成' ($null -ne $final -and $final.status -eq 'COMPLETED') ("status={0}" -f ($final.status))

# 2) 摘要内容与九字段
$summary = Send-Json -Method 'GET' -Path "/api/v1/papers/$PaperIdA/analysis" -Token $token
$content = $summary.Body.data.content
$required = @('researchProblem', 'method', 'dataAndMaterials', 'experiments', 'results', 'innovations', 'limitations', 'conclusions', 'keywords', 'sources')
$missing = @($required | Where-Object { -not ($content.PSObject.Properties.Name -contains $_) })
Check '摘要包含九个结构化字段' ($summary.Status -eq 200 -and $missing.Count -eq 0) ("missing=" + ($missing -join ',') + " status=" + $summary.Body.data.status)
Check '证据来源不少于 3 条' (@($content.sources).Count -ge 3) ("sources={0}" -f @($content.sources).Count)
Check '摘要版本按基线递增 1' ($summary.Body.data.version -eq ($baseVersion + 1)) ("version={0} base={1}" -f $summary.Body.data.version, $baseVersion)
Check '记录模型名' ([bool]$summary.Body.data.modelName) ("model={0}" -f $summary.Body.data.modelName)

# 3) 再次生成应递增版本
$task2 = Send-Json -Method 'POST' -Path "/api/v1/papers/$PaperIdA/analysis" -Token $token
$null = Wait-Task -TaskId $task2.Body.data.id -Token $token
$summary2 = Send-Json -Method 'GET' -Path "/api/v1/papers/$PaperIdA/analysis" -Token $token
Check '重复生成摘要保留版本历史' ($summary2.Body.data.version -eq ($baseVersion + 2)) ("version={0}" -f $summary2.Body.data.version)

# 4) 比较参数校验
$one = Send-Json -Method 'POST' -Path '/api/v1/papers/compare' -Token $token -Body @{ paperIds = @($PaperIdA) }
Check '只选 1 篇返回 42200' ($one.Status -eq 422 -and $one.Body.code -eq 42200) ("status={0}" -f $one.Status)

$five = Send-Json -Method 'POST' -Path '/api/v1/papers/compare' -Token $token -Body @{ paperIds = @($PaperIdA, $PaperIdB, 1, 2, 3) }
Check '超过 4 篇被拒 42200' ($five.Status -eq 422 -and $five.Body.code -eq 42200) ("status={0}" -f $five.Status)

# 5) 正常比较
$cmp = Send-Json -Method 'POST' -Path '/api/v1/papers/compare' -Token $token -Body @{ paperIds = @($PaperIdA, $PaperIdB) }
$dims = @($cmp.Body.data.result.dimensions)
Check '两篇文献比较成功' ($cmp.Status -eq 200 -and $cmp.Body.data.status -eq 'COMPLETED' -and $dims.Count -ge 6) ("status={0} dimensions={1} excluded={2}" -f $cmp.Body.data.status, $dims.Count, @($cmp.Body.data.excluded).Count)

# 6) 含不存在文献时明确排除
$cmpEx = Send-Json -Method 'POST' -Path '/api/v1/papers/compare' -Token $token -Body @{ paperIds = @($PaperIdA, 999999) }
Check '不存在文献被排除并说明原因' ($cmpEx.Status -eq 200 -and @($cmpEx.Body.data.excluded).Count -eq 1 -and $cmpEx.Body.data.excluded[0].reason) ("excluded={0} status={1}" -f @($cmpEx.Body.data.excluded).Count, $cmpEx.Body.data.status)

# 7) 越权
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "ana$suffix@research.local"; password = 'Other@123456'; displayName = '越权测试' }
$otherToken = $other.Body.data.accessToken
$otherSummary = Send-Json -Method 'GET' -Path "/api/v1/papers/$PaperIdA/analysis" -Token $otherToken
Check '他人读取摘要被拒' ($otherSummary.Status -eq 403 -and $otherSummary.Body.code -eq 40300) ("status={0}" -f $otherSummary.Status)

$otherCmp = Send-Json -Method 'POST' -Path '/api/v1/papers/compare' -Token $otherToken -Body @{ paperIds = @($PaperIdA, $PaperIdB) }
Check '他人比较时文献被排除' ($otherCmp.Status -eq 200 -and $otherCmp.Body.data.status -eq 'INSUFFICIENT') ("status={0} excluded={1}" -f $otherCmp.Body.data.status, @($otherCmp.Body.data.excluded).Count)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
