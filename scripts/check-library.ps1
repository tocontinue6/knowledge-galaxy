# 文献中心自检（切片 5 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-library.ps1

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

Write-Host '==== 文献中心自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample-rich.pdf'
if (-not (Test-Path $sample)) { Write-Host "缺少夹具：$sample" -ForegroundColor Red; exit 2 }

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken

$p1 = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-文献中心A'; description = '切片5'; researchField = '人工智能' }
$p2 = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-文献中心B'; description = '切片5'; researchField = '人工智能' }
$projectA = $p1.Body.data.id
$projectB = $p2.Body.data.id
Check '创建两个项目' ($p1.Status -eq 200 -and $p2.Status -eq 200) ("A={0} B={1}" -f $projectA, $projectB)

# 上传解析，自动建立 A 的关联
$upload = Send-Upload -Path "/api/v1/projects/$projectA/files" -FilePath $sample -Token $token
$fileId = $upload.Body.data.fileId
$null = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
$paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
$paperId = $paper.Body.data.id
Check '解析后自动关联' ($paper.Status -eq 200 -and $paperId) ("paperId={0}" -f $paperId)

# 项目文献列表
$listA = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectA/papers?pageNum=1&pageSize=20" -Token $token
$item = @($listA.Body.data.records)[0]
Check '项目文献列表' ($listA.Status -eq 200 -and $item.paperId -eq $paperId -and $item.readingStatus -eq 'UNREAD') ("records={0} status={1}" -f @($listA.Body.data.records).Count, $item.readingStatus)

# 关键字与状态筛选
$kw = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectA/papers?keyword=SciRet&pageNum=1&pageSize=20" -Token $token
$kwMiss = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectA/papers?keyword=nonexistent&pageNum=1&pageSize=20" -Token $token
Check '关键字筛选生效' ($kw.Status -eq 200 -and @($kw.Body.data.records).Count -eq 1 -and @($kwMiss.Body.data.records).Count -eq 0) ("hit={0} miss={1}" -f @($kw.Body.data.records).Count, @($kwMiss.Body.data.records).Count)

# 更新阅读属性
$upd = Send-Json -Method 'PUT' -Path "/api/v1/projects/$projectA/papers/$paperId" -Token $token -Body @{ readingStatus = 'READING'; tags = @('综述','方法论'); isFavorite = $true; lastReadPage = 2 }
Check '更新阅读状态与标签' ($upd.Status -eq 200 -and $upd.Body.data.readingStatus -eq 'READING' -and $upd.Body.data.isFavorite -eq $true -and @($upd.Body.data.tags).Count -eq 2 -and $upd.Body.data.lastReadPage -eq 2) ("status={0} tags={1} page={2}" -f $upd.Body.data.readingStatus, @($upd.Body.data.tags).Count, $upd.Body.data.lastReadPage)

$favFilter = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectA/papers?favorite=true&pageNum=1&pageSize=20" -Token $token
Check '仅收藏筛选生效' ($favFilter.Status -eq 200 -and @($favFilter.Body.data.records).Count -eq 1) ("records={0}" -f @($favFilter.Body.data.records).Count)

# 关联到第二个项目
$link = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectB/papers" -Token $token -Body @{ paperId = $paperId }
Check '文献可关联到第二个项目' ($link.Status -eq 200 -and $link.Body.data.paperId -eq $paperId) ("status={0}" -f $link.Status)

$dupLink = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectB/papers" -Token $token -Body @{ paperId = $paperId }
Check '重复关联返回 40900' ($dupLink.Status -eq 409 -and $dupLink.Body.code -eq 40900) ("status={0} code={1}" -f $dupLink.Status, $dupLink.Body.code)

# 解除 A 的关联不影响 B
$unlink = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectA/papers/$paperId" -Token $token
$listAfterA = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectA/papers?pageNum=1&pageSize=20" -Token $token
$listB = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectB/papers?pageNum=1&pageSize=20" -Token $token
Check '解除关联只影响当前项目' ($unlink.Status -eq 200 -and @($listAfterA.Body.data.records).Count -eq 0 -and @($listB.Body.data.records).Count -eq 1) ("A={0} B={1}" -f @($listAfterA.Body.data.records).Count, @($listB.Body.data.records).Count)

$paperStill = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId" -Token $token
Check '解除关联后文献本体仍在' ($paperStill.Status -eq 200) ("status={0}" -f $paperStill.Status)

# 孤儿文献：解除全部关联后创建者仍可见、可重新关联
$unlinkB = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectB/papers/$paperId" -Token $token
$orphanGlobal = Send-Json -Method 'GET' -Path '/api/v1/papers?pageNum=1&pageSize=50' -Token $token
$orphanItem = @($orphanGlobal.Body.data.records | Where-Object { $_.id -eq $paperId })[0]
Check '孤儿文献对创建者仍可见' ($unlinkB.Status -eq 200 -and $orphanItem -and $orphanItem.projectCount -eq 0) ("visible={0} projectCount={1}" -f ($null -ne $orphanItem), $(if ($orphanItem) { $orphanItem.projectCount } else { 'n/a' }))

$relink = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectA/papers" -Token $token -Body @{ paperId = $paperId }
Check '孤儿文献可重新关联' ($relink.Status -eq 200) ("status={0}" -f $relink.Status)

# 全局文献
$global = Send-Json -Method 'GET' -Path '/api/v1/papers?pageNum=1&pageSize=20' -Token $token
$globalItem = @($global.Body.data.records | Where-Object { $_.id -eq $paperId })[0]
Check '全局文献含关联项目数' ($global.Status -eq 200 -and $globalItem -and $globalItem.projectCount -eq 1) ("projectCount={0}" -f $globalItem.projectCount)

# 元数据编辑
$edit = Send-Json -Method 'PUT' -Path "/api/v1/papers/$paperId" -Token $token -Body @{ title = '人工修正后的标题'; authors = @('张三','李四'); keywords = @('知识管理'); publicationYear = 2025; journal = '测试期刊'; doi = '10.1000/test'; abstractText = '这是人工修正的摘要' }
Check '元数据可人工修正' ($edit.Status -eq 200 -and $edit.Body.data.title -eq '人工修正后的标题' -and @($edit.Body.data.authors).Count -eq 2 -and $edit.Body.data.metadataSource -eq 'MANUAL') ("title={0} source={1}" -f $edit.Body.data.title, $edit.Body.data.metadataSource)

# 越权：他人不可见全局文献，也不能关联
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "lib$suffix@research.local"; password = 'Other@123456'; displayName = '越权测试' }
$otherToken = $other.Body.data.accessToken
$otherGlobal = Send-Json -Method 'GET' -Path '/api/v1/papers?pageNum=1&pageSize=20' -Token $otherToken
$otherProject = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $otherToken -Body @{ name = '他人项目'; description = 'x'; researchField = 'x' }
$otherLink = Send-Json -Method 'POST' -Path "/api/v1/projects/$($otherProject.Body.data.id)/papers" -Token $otherToken -Body @{ paperId = $paperId }
Check '他人全局列表不可见该文献' (@($otherGlobal.Body.data.records).Count -eq 0) ("records={0}" -f @($otherGlobal.Body.data.records).Count)
Check '他人无法关联我的文献' ($otherLink.Status -eq 403 -and $otherLink.Body.code -eq 40300) ("status={0}" -f $otherLink.Status)

# 清理
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectA" -Token $token
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectB" -Token $token
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$($otherProject.Body.data.id)" -Token $otherToken

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
