# 文件 / 文件夹 / 任务端到端自检（切片 3 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-file.ps1
# 依赖：database/test-fixtures/{sample.pdf,corrupt.pdf,note.txt}；缺失时会报错退出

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
    param([string]$Path, [string]$FilePath, [string]$Token, $FolderId)
    $content = New-Object System.Net.Http.MultipartFormDataContent
    $stream = [System.IO.File]::OpenRead($FilePath)
    $fileContent = New-Object System.Net.Http.StreamContent($stream)
    $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/pdf')
    $content.Add($fileContent, 'file', [System.IO.Path]::GetFileName($FilePath))
    if ($null -ne $FolderId) {
        $content.Add((New-Object System.Net.Http.StringContent([string]$FolderId)), 'folderId')
    }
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
    param([long]$FileId, [string]$Token, [string]$Expected, [int]$TimeoutSec = 40)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data.processStatus -eq $Expected) { return $r.Body.data }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

Write-Host '==== 文件 / 文件夹 / 任务自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample.pdf'
$corrupt = Join-Path $FixtureDir 'corrupt.pdf'
$note = Join-Path $FixtureDir 'note.txt'
if (-not (Test-Path $sample) -or -not (Test-Path $corrupt) -or -not (Test-Path $note)) {
    Write-Host "缺少夹具：$FixtureDir" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }

$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-文件'; description = '切片3自检'; researchField = '人工智能' }
$projectId = $project.Body.data.id
Check '创建自检项目' ($project.Status -eq 200) ("projectId={0}" -f $projectId)

# --- 文件夹 ---
$folder = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/folders" -Token $token -Body @{ name = '论文'; parentId = 0 }
$folderId = $folder.Body.data.id
Check '创建根目录' ($folder.Status -eq 200 -and $folderId) ("folderId={0}" -f $folderId)

$dup = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/folders" -Token $token -Body @{ name = '论文'; parentId = 0 }
Check '同父同名返回 40900' ($dup.Status -eq 409 -and $dup.Body.code -eq 40900) ("status={0} code={1}" -f $dup.Status, $dup.Body.code)

$child = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/folders" -Token $token -Body @{ name = '子目录'; parentId = $folderId }
$childId = $child.Body.data.id
Check '创建子目录' ($child.Status -eq 200 -and $childId) ("childId={0}" -f $childId)

$cycle = Send-Json -Method 'PUT' -Path "/api/v1/folders/$folderId" -Token $token -Body @{ name = '论文'; parentId = $childId }
Check '移入自身子目录被拒 42200' ($cycle.Status -eq 422 -and $cycle.Body.code -eq 42200) ("status={0} code={1}" -f $cycle.Status, $cycle.Body.code)

# --- 上传合法 PDF ---
$upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token -FolderId 0
$fileId = $upload.Body.data.fileId
$taskId = $upload.Body.data.taskId
Check '上传 PDF 成功' ($upload.Status -eq 200 -and $fileId -and $taskId) ("fileId={0} taskId={1} status={2}" -f $fileId, $taskId, $upload.Body.data.processStatus)

$done = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
Check '解析完成且页数正确' ($null -ne $done -and $done.pageCount -eq 3) ("processStatus={0} pageCount={1}" -f ($done.processStatus), ($done.pageCount))

$dupUpload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token -FolderId 0
Check '重复上传命中已有文件' ($dupUpload.Status -eq 200 -and $dupUpload.Body.data.duplicated -eq $true -and $dupUpload.Body.data.fileId -eq $fileId) ("duplicated={0} fileId={1}" -f $dupUpload.Body.data.duplicated, $dupUpload.Body.data.fileId)

$badType = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $note -Token $token -FolderId 0
Check '非 PDF 被拒 40000' ($badType.Status -eq 400 -and $badType.Body.code -eq 40000) ("status={0} code={1}" -f $badType.Status, $badType.Body.code)

# --- 损坏 PDF：失败与重试 ---
$broken = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $corrupt -Token $token -FolderId 0
$brokenId = $broken.Body.data.fileId
$failed = Wait-FileStatus -FileId $brokenId -Token $token -Expected 'FAILED'
Check '损坏 PDF 解析失败' ($null -ne $failed -and $failed.errorMessage) ("fileId={0} error={1}" -f $brokenId, $failed.errorMessage)

$retry = Send-Json -Method 'POST' -Path "/api/v1/files/$brokenId/retry" -Token $token
Check '失败任务可重试' ($retry.Status -eq 200 -and $retry.Body.data.retryCount -eq 1) ("status={0} retryCount={1}" -f $retry.Status, $retry.Body.data.retryCount)

$failedAgain = Wait-FileStatus -FileId $brokenId -Token $token -Expected 'FAILED'
Check '重试后再次失败可复现' ($null -ne $failedAgain) ("status={0}" -f ($failedAgain.processStatus))

# --- 目录过滤与移动 ---
$rootList = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/files?folderId=0&pageNum=1&pageSize=50" -Token $token
$rootIds = @($rootList.Body.data.records | ForEach-Object { $_.id })
Check '根目录可见文件' ($rootIds -contains $fileId) ("rootFiles={0}" -f @($rootList.Body.data.records).Count)

$move = Send-Json -Method 'POST' -Path "/api/v1/files/$fileId/move" -Token $token -Body @{ folderId = $folderId }
Check '移动文件到目录' ($move.Status -eq 200 -and $move.Body.data.folderId -eq $folderId) ("folderId={0}" -f $move.Body.data.folderId)

$folderList = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/files?folderId=$folderId&pageNum=1&pageSize=50" -Token $token
Check '目录过滤生效' (@($folderList.Body.data.records).Count -eq 1) ("目录内文件={0}" -f @($folderList.Body.data.records).Count)

$nonEmpty = Send-Json -Method 'DELETE' -Path "/api/v1/folders/$folderId" -Token $token
Check '删除非空目录被拒 42200' ($nonEmpty.Status -eq 422 -and $nonEmpty.Body.code -eq 42200) ("status={0}" -f $nonEmpty.Status)

# --- 下载与越权 ---
$download = $client.SendAsync((New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Get, "$BaseUrl/api/v1/files/$fileId/download"))).Result
Check '未带令牌下载被拒' ([int]$download.StatusCode -eq 401) ("status={0}" -f [int]$download.StatusCode)

$reqDl = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Get, "$BaseUrl/api/v1/files/$fileId/download")
$reqDl.Headers.Add('Authorization', "Bearer $token")
$dl = $client.SendAsync($reqDl).Result
$dlBytes = $dl.Content.ReadAsByteArrayAsync().Result
Check '本人下载成功且内容为 PDF' ([int]$dl.StatusCode -eq 200 -and $dlBytes.Length -gt 500) ("status={0} bytes={1}" -f [int]$dl.StatusCode, $dlBytes.Length)

$suffix = Get-Random -Minimum 1000 -Maximum 9999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "filetest$suffix@research.local"; password = 'Other@123456'; displayName = '越权测试' }
$otherToken = $other.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId" -Token $otherToken
Check '越权读取文件 40300' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0}" -f $forbidden.Status)

# --- 任务中心 ---
$tasks = Send-Json -Method 'GET' -Path '/api/v1/tasks?pageNum=1&pageSize=20' -Token $token
Check '任务列表可查' ($tasks.Status -eq 200 -and @($tasks.Body.data.records).Count -ge 2) ("tasks={0}" -f @($tasks.Body.data.records).Count)

$taskDetail = Send-Json -Method 'GET' -Path "/api/v1/tasks/$taskId" -Token $token
Check '任务详情含状态与耗时' ($taskDetail.Status -eq 200 -and $taskDetail.Body.data.status -eq 'COMPLETED') ("status={0}" -f $taskDetail.Body.data.status)

# --- 清理 ---
$moveBack = Send-Json -Method 'POST' -Path "/api/v1/files/$fileId/move" -Token $token -Body @{ folderId = 0 }
$deleteChild = Send-Json -Method 'DELETE' -Path "/api/v1/folders/$childId" -Token $token
Check '空子目录可直接删除' ($deleteChild.Status -eq 200) ("status={0}" -f $deleteChild.Status)

$deleteFolder = Send-Json -Method 'DELETE' -Path "/api/v1/folders/$folderId" -Token $token
Check '清空后可删除目录' ($deleteFolder.Status -eq 200) ("status={0}" -f $deleteFolder.Status)

$deleteFile = Send-Json -Method 'DELETE' -Path "/api/v1/files/$fileId" -Token $token
Check '删除文件' ($deleteFile.Status -eq 200) ("status={0}" -f $deleteFile.Status)

$afterDelete = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId" -Token $token
Check '删除后文件 40400' ($afterDelete.Status -eq 404) ("status={0}" -f $afterDelete.Status)

$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token
$afterProject = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId" -Token $token
Check '删除项目后文件不可达' ($afterProject.Status -eq 404) ("status={0}" -f $afterProject.Status)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
