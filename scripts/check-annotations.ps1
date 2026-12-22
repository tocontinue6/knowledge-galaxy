# PDF 批注（六类统一批注模型）接口自检
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-annotations.ps1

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
        if ($Body -is [string]) {
            $json = $Body
        } else {
            $json = $Body | ConvertTo-Json -Depth 8 -Compress
        }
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

Write-Host '==== PDF 批注自检 ====' -ForegroundColor Cyan

$sample = Join-Path $FixtureDir 'sample-rich.pdf'
if (-not (Test-Path $sample)) {
    Write-Host "缺少夹具：$sample" -ForegroundColor Red
    exit 2
}

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败：demo 账号不可用' -ForegroundColor Red; exit 2 }

$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-批注'; description = '统一批注模型自检'; researchField = '人工智能' }
$projectId = $project.Body.data.id
$upload = Send-Upload -Path "/api/v1/projects/$projectId/files" -FilePath $sample -Token $token
$fileId = $upload.Body.data.fileId
$done = Wait-FileStatus -FileId $fileId -Token $token -Expected 'COMPLETED'
$paper = Send-Json -Method 'GET' -Path "/api/v1/files/$fileId/paper" -Token $token
$paperId = $paper.Body.data.id
Check '准备文献' ($null -ne $done -and $paperId) ("paperId={0}" -f $paperId)
if (-not $paperId) { exit 2 }

$createdIds = @()

# 1) 六类批注创建
$cases = @(
    @{ type = 'HIGHLIGHT'; color = '#ffd400'; body = '{"pageNumber":1,"quote":"highlight quote","comment":"高亮批注","annotationType":"HIGHLIGHT","color":"#ffd400","rects":[{"x":0.1,"y":0.2,"width":0.3,"height":0.02}],"tags":["方法","实验"],"prefixText":"前文","suffixText":"后文","pageWidth":595.28,"pageHeight":841.89}' },
    @{ type = 'UNDERLINE'; color = '#ff6666'; body = '{"pageNumber":1,"quote":"underline quote","comment":"下划线批注","annotationType":"UNDERLINE","color":"#ff6666","rects":[{"x":0.1,"y":0.3,"width":0.3,"height":0.02}]}' },
    @{ type = 'TEXT'; color = '#5fb236'; body = '{"pageNumber":1,"quote":"text quote","comment":"文字批注","annotationType":"TEXT","color":"#5fb236","rects":[{"x":0.1,"y":0.4,"width":0.2,"height":0.02}]}' },
    @{ type = 'NOTE'; color = '#2ea8e5'; body = '{"pageNumber":1,"comment":"便签内容","annotationType":"NOTE","color":"#2ea8e5","rects":[]}' },
    @{ type = 'AREA'; color = '#a28ae5'; body = '{"pageNumber":1,"comment":"区域框选","annotationType":"AREA","color":"#a28ae5","rects":[{"x":0.2,"y":0.2,"width":0.4,"height":0.3}]}' },
    @{ type = 'INK'; color = '#343a40'; body = '{"pageNumber":1,"comment":"墨迹批注","annotationType":"INK","color":"#343a40","rects":[],"extra":{"inkPaths":[[{"x":0.1,"y":0.1},{"x":0.2,"y":0.2},{"x":0.3,"y":0.15}]]}}' }
)

foreach ($c in $cases) {
    $r = Send-Json -Method 'POST' -Path "/api/v1/papers/$paperId/annotations" -Token $token -Body $c.body
    $ok = $r.Status -eq 200 -and $r.Body.code -eq 200 -and $r.Body.data.annotationType -eq $c.type -and $r.Body.data.source -eq 'LOCAL' -and $r.Body.data.syncStatus -eq 'LOCAL_ONLY' -and $r.Body.data.color -eq $c.color
    Check ("创建 {0}" -f $c.type) $ok ("status={0} id={1} color={2}" -f $r.Status, $r.Body.data.id, $r.Body.data.color)
    if ($r.Body.data.id) { $createdIds += [long]$r.Body.data.id }
    if ($c.type -eq 'HIGHLIGHT' -and $r.Body.data) {
        Check '高亮锚点与标签持久化' ($r.Body.data.tags -contains '方法' -and $r.Body.data.prefixText -eq '前文' -and $r.Body.data.suffixText -eq '后文' -and $r.Body.data.pageWidth -eq 595.28) ("tags={0}" -f ($r.Body.data.tags -join ','))
    }
    if ($c.type -eq 'INK' -and $r.Body.data) {
        $paths = $r.Body.data.extra.inkPaths
        Check '墨迹路径持久化' ($null -ne $paths -and @($paths).Count -eq 1 -and @($paths[0]).Count -eq 3) ("paths={0}" -f @($paths).Count)
    }
}

# 2) 列表与筛选
$all = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
Check '列表返回 6 条' ($all.Status -eq 200 -and @($all.Body.data).Count -eq 6) ("count={0}" -f @($all.Body.data).Count)
$byType = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations?type=AREA" -Token $token
Check '按类型筛选' (@($byType.Body.data).Count -eq 1 -and $byType.Body.data[0].annotationType -eq 'AREA') ("count={0}" -f @($byType.Body.data).Count)
$bySource = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations?source=LOCAL" -Token $token
Check '按来源筛选' (@($bySource.Body.data).Count -eq 6) ("count={0}" -f @($bySource.Body.data).Count)
$byTag = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations?tag=%E6%96%B9%E6%B3%95" -Token $token
Check '按标签筛选' (@($byTag.Body.data).Count -eq 1) ("count={0}" -f @($byTag.Body.data).Count)

# 3) 更新与非法参数
$firstId = $createdIds[0]
$update = Send-Json -Method 'PUT' -Path "/api/v1/annotations/$firstId" -Token $token -Body @{ comment = '更新后的批注'; color = '#e03131'; tags = @('已更新') }
Check '更新批注内容/颜色/标签' ($update.Status -eq 200 -and $update.Body.data.comment -eq '更新后的批注' -and $update.Body.data.color -eq '#e03131' -and ($update.Body.data.tags -contains '已更新')) ("status={0}" -f $update.Status)

$badType = Send-Json -Method 'POST' -Path "/api/v1/papers/$paperId/annotations" -Token $token -Body '{"pageNumber":1,"annotationType":"UNKNOWN","rects":[]}'
Check '非法批注类型被拒' ($badType.Status -eq 400) ("status={0}" -f $badType.Status)
$badColor = Send-Json -Method 'POST' -Path "/api/v1/papers/$paperId/annotations" -Token $token -Body '{"pageNumber":1,"annotationType":"HIGHLIGHT","color":"NOT_A_COLOR","rects":[]}'
Check '非法颜色被拒' ($badColor.Status -eq 400) ("status={0}" -f $badColor.Status)

# 4) 越权
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "ann$suffix@research.local"; password = 'Other@123456'; displayName = '批注越权测试' }
$otherToken = $other.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $otherToken
Check '越权访问批注被拒' ($forbidden.Status -eq 403 -or $forbidden.Status -eq 404) ("status={0}" -f $forbidden.Status)

# 5) 删除
$del = Send-Json -Method 'DELETE' -Path "/api/v1/annotations/$firstId" -Token $token
$afterDel = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
Check '软删除批注' ($del.Status -eq 200 -and @($afterDel.Body.data).Count -eq 5) ("count={0}" -f @($afterDel.Body.data).Count)

# 6) 清理
foreach ($id in $createdIds) { $null = Send-Json -Method 'DELETE' -Path "/api/v1/annotations/$id" -Token $token }
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
