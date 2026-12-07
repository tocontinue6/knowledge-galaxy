# 文献解析与阅读接口自检（切片 4 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-literature.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$FixtureDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'database\test-fixtures')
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
        $json = $Body | ConvertTo-Json -Depth 6 -Compress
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
    $parsed = $null
    if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
    $stream.Dispose()
    return @{ Status = [int]$response.StatusCode; Body = $parsed }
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

Write-Host '==== 文献解析与阅读自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample.pdf'
$notext = Join-Path $FixtureDir 'notext.pdf'
if (-not (Test-Path $sample) -or -not (Test-Path $notext)) {
    Write-Host "缺少夹具：$FixtureDir" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-文献'; description = '切片4自检'; researchField = '人工智能' }
$projectId = $project.Body.data.id
Check '创建自检项目' ($project.Status -eq 200) ("projectId={0}" -f $projectId)

# 1) 上传并解析
$upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token
$fileId = $upload.Body.data.fileId
$done = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
Check 'PDF 解析完成' ($null -ne $done -and $done.pageCount -eq 3) ("pageCount={0}" -f ($done.pageCount))

# 2) 文献详情
$paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
$paperId = $paper.Body.data.id
Check '按文件查到文献' ($paper.Status -eq 200 -and $paperId) ("paperId={0} title={1}" -f $paperId, $paper.Body.data.title)
Check '解析状态与计数' ($paper.Body.data.parseStatus -eq 'COMPLETED' -and $paper.Body.data.chunkCount -ge 1) ("chunks={0} lang={1}" -f $paper.Body.data.chunkCount, $paper.Body.data.language)

# 3) 页码与文本对应（物理页语义）
$page1 = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/pages/1" -Token $token
$page3 = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/pages/3" -Token $token
Check '第 1 页文本对应' ($page1.Status -eq 200 -and $page1.Body.data.text -match 'page 1') ("chars={0}" -f $page1.Body.data.charCount)
Check '第 3 页文本对应' ($page3.Status -eq 200 -and $page3.Body.data.text -match 'page 3') ("chars={0}" -f $page3.Body.data.charCount)

$outOfRange = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/pages/99" -Token $token
Check '越界页码被拒' ($outOfRange.Status -eq 400) ("status={0}" -f $outOfRange.Status)

# 4) 目录（夹具含 Abstract / 1 Introduction / 2 Methods 三个标题）
$outline = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/outline" -Token $token
$outlineItems = @($outline.Body.data)
$firstItem = if ($outlineItems.Count -gt 0) { $outlineItems[0] } else { $null }
Check '目录聚合出章节与页码' ($outline.Status -eq 200 -and $outlineItems.Count -ge 2 -and $firstItem.pageNumber -ge 1) ("items={0} first={1}@{2}" -f $outlineItems.Count, $firstItem.title, $firstItem.pageNumber)

# 5) 重新解析幂等
$reparse = Send-Json -Method 'POST' -Path "/api/v1/files/$fileId/reparse" -Token $token
Check '触发重新解析' ($reparse.Status -eq 200 -and $reparse.Body.data.id) ("taskId={0}" -f $reparse.Body.data.id)
$again = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
$pageAfter = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/pages/1" -Token $token
Check '重解析后页数据不重复且可读' ($null -ne $again -and $pageAfter.Status -eq 200 -and $pageAfter.Body.data.text -match 'page 1') ("status={0}" -f ($again.processStatus))

# 6) 无文本层 PDF
$uploadNoText = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $notext -Token $token
$noTextId = $uploadNoText.Body.data.fileId
$noTextDone = Wait-FileStatus -FileId $noTextId -Token $token -Expected 'FAILED'
Check '无文本层 PDF 明确失败' ($null -ne $noTextDone -and $noTextDone.errorMessage -match 'OCR') ("error={0}" -f ($noTextDone.errorMessage))

# 7) 越权读取文献
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "lit$suffix@research.local"; password = 'Other@123456'; displayName = '越权测试' }
$otherToken = $other.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId" -Token $otherToken
Check '越权读取文献被拒' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0}" -f $forbidden.Status)

# 8) 清理
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token
$after = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId" -Token $token
# 文献是跨项目共享实体：解除项目关联后，创建者仍可在个人文献库访问并重新关联
Check '删除项目后创建者仍可访问' ($after.Status -eq 200) ("status={0}" -f $after.Status)
$otherAfter = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId" -Token $otherToken
Check '删除项目后其他人不可访问' ($otherAfter.Status -eq 403 -or $otherAfter.Status -eq 404) ("status={0} code={1}" -f $otherAfter.Status, $otherAfter.Body.code)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
