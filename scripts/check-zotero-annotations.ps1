# Zotero 批注导入与阅读器还原（P1-4）接口自检
# 前置条件：后端以 ZOTERO_DEV_API_KEY_ENABLED=true 且 ZOTERO_API_BASE_URL 指向本地 mock 服务启动
#   node database/test-fixtures/zotero-mock-server.mjs 18089
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-zotero-annotations.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080'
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
        if ($Body -is [string]) { $json = $Body } else { $json = $Body | ConvertTo-Json -Depth 8 -Compress }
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

function Wait-JobTerminal {
    param([long]$JobId, [string]$Token, [int]$TimeoutSec = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/zotero/import-jobs/$JobId`?page=1&pageSize=50" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data) {
            $status = $r.Body.data.job.status
            if ($status -eq 'SUCCEEDED' -or $status -eq 'PARTIAL_SUCCESS' -or $status -eq 'FAILED' -or $status -eq 'CANCELLED') {
                return $r.Body.data
            }
        }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

Write-Host '==== Zotero 批注导入自检 ====' -ForegroundColor Cyan

# 1) 准备临时账号、项目与连接
$suffix = Get-Random -Minimum 10000 -Maximum 99999
$register = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "zann$suffix@research.local"; password = 'Zann@123456'; displayName = 'Zotero批注测试' }
$token = $register.Body.data.accessToken
if (-not $token) { Write-Host '注册临时账号失败' -ForegroundColor Red; exit 2 }
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-Zotero批注'; description = 'P1-4 批注导入自检'; researchField = '人工智能' }
$projectId = $project.Body.data.id
$connect = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/api-key' -Token $token -Body @{ apiKey = 'mock-key-123' }
$connId = $connect.Body.data.id
Check '准备项目与连接' ($projectId -and $connId) ("projectId={0} connId={1}" -f $projectId, $connId)
if (-not $projectId -or -not $connId) { exit 2 }

# 2) 导入含 PDF 与六类批注的动态条目（每次使用唯一 key，避免外部映射残留导致重复运行冲突）
$itemKey = "ITEMR$suffix"
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $itemKey + '"],"includeAnnotations":true}')
$detail = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$item = @($detail.items)[0]
$paperId = $item.paperId
Check '含批注条目导入成功' ($detail.job.status -eq 'SUCCEEDED' -and $item.status -eq 'SUCCEEDED' -and $paperId) ("status={0} paperId={1}" -f $detail.job.status, $paperId)
if (-not $paperId) { exit 2 }

# 3) 批注列表：六类批注、来源与同步状态
$list = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
$anns = @($list.Body.data)
$types = @($anns | ForEach-Object { $_.annotationType } | Sort-Object)
Check '导入六类批注' ($list.Status -eq 200 -and $anns.Count -eq 6 -and ($types -join ',') -eq 'AREA,HIGHLIGHT,INK,NOTE,TEXT,UNDERLINE') ("count={0} types={1}" -f $anns.Count, ($types -join ','))
$allZotero = @($anns | Where-Object { $_.source -eq 'ZOTERO' -and $_.syncStatus -eq 'SYNCED' }).Count
Check '批注来源与同步状态正确' ($allZotero -eq 6) ("zoteroSynced={0}" -f $allZotero)

$highlight = $anns | Where-Object { $_.annotationType -eq 'HIGHLIGHT' } | Select-Object -First 1
$rect = @($highlight.rects)[0]
Check '高亮颜色/原文/评论/标签保留' ($highlight.color -eq '#ffd400' -and $highlight.quote -eq 'Mock highlight text' -and $highlight.comment -eq '高亮评论' -and ($highlight.tags -contains '方法') -and $highlight.annotationSortIndex) ("color={0} quote={1} tags={2}" -f $highlight.color, $highlight.quote, ($highlight.tags -join ','))
Check '高亮坐标已归一化' ($highlight.pageNumber -eq 1 -and $null -ne $rect -and $rect.x -ge 0 -and $rect.x -le 1 -and $rect.y -ge 0 -and $rect.y -le 1 -and $rect.width -gt 0 -and $rect.width -le 1 -and $rect.height -gt 0 -and $rect.height -le 1) ("rect x={0} y={1} w={2} h={3}" -f $rect.x, $rect.y, $rect.width, $rect.height)
Check '锚点与文件哈希写入' ($highlight.pageWidth -gt 0 -and $highlight.pageHeight -gt 0 -and $highlight.pdfFileHash -and $highlight.pdfFileHash.Length -eq 64) ("pageWidth={0} pageHeight={1} hashLen={2}" -f $highlight.pageWidth, $highlight.pageHeight, $highlight.pdfFileHash.Length)

$underline = $anns | Where-Object { $_.annotationType -eq 'UNDERLINE' } | Select-Object -First 1
Check '下划线批注导入' ($underline.color -eq '#ff6666' -and $underline.quote -eq 'Mock underline text' -and @($underline.rects).Count -eq 1) ("color={0} rects={1}" -f $underline.color, @($underline.rects).Count)
$textAnn = $anns | Where-Object { $_.annotationType -eq 'TEXT' } | Select-Object -First 1
Check '文字批注内容导入' ($textAnn.comment -eq '这是一条文字批注' -and $textAnn.color -eq '#5fb236') ("comment={0}" -f $textAnn.comment)
$note = $anns | Where-Object { $_.annotationType -eq 'NOTE' } | Select-Object -First 1
Check '便签内容导入' ($note.comment -eq '这是便签内容' -and $note.color -eq '#2ea8e5' -and @($note.rects).Count -eq 0) ("comment={0}" -f $note.comment)
$area = $anns | Where-Object { $_.annotationType -eq 'AREA' } | Select-Object -First 1
Check '区域框选导入' ($area.comment -eq '区域批注' -and $area.color -eq '#a28ae5' -and @($area.rects).Count -eq 1) ("comment={0} rects={1}" -f $area.comment, @($area.rects).Count)
$ink = $anns | Where-Object { $_.annotationType -eq 'INK' } | Select-Object -First 1
$inkPaths = $ink.extra.inkPaths
Check '墨迹路径归一化导入' ($ink.comment -eq '墨迹批注' -and $null -ne $inkPaths -and @($inkPaths).Count -eq 1 -and @($inkPaths[0]).Count -eq 3) ("paths={0} points={1}" -f @($inkPaths).Count, @($inkPaths[0]).Count)

# 4) 只读：Zotero 导入批注不可修改与删除
$update = Send-Json -Method 'PUT' -Path "/api/v1/annotations/$($highlight.id)" -Token $token -Body @{ comment = '尝试修改' }
Check 'Zotero 批注不可修改' ($update.Status -eq 422 -and $update.Body.code -eq 42200) ("status={0} code={1}" -f $update.Status, $update.Body.code)
$delete = Send-Json -Method 'DELETE' -Path "/api/v1/annotations/$($highlight.id)" -Token $token
Check 'Zotero 批注不可删除' ($delete.Status -eq 422 -and $delete.Body.code -eq 42200) ("status={0} code={1}" -f $delete.Status, $delete.Body.code)

# 5) 筛选：来源与类型
$bySource = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations`?source=ZOTERO" -Token $token
Check '按来源筛选 Zotero 批注' (@($bySource.Body.data).Count -eq 6) ("count={0}" -f @($bySource.Body.data).Count)
$byType = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations`?type=INK" -Token $token
Check '按类型筛选墨迹批注' (@($byType.Body.data).Count -eq 1) ("count={0}" -f @($byType.Body.data).Count)
$byLocal = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations`?source=LOCAL" -Token $token
Check '本地来源无批注' (@($byLocal.Body.data).Count -eq 0) ("count={0}" -f @($byLocal.Body.data).Count)

# 6) 幂等：重复导入跳过，刷新元数据不重复创建批注
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $itemKey + '"]}')
$again = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $itemKey + '"],"refreshMetadata":true}')
$refreshed = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$after = Send-Json -Method 'GET' -Path "/api/v1/papers/$paperId/annotations" -Token $token
Check '重复导入与刷新均不重复创建批注' ($again.job.status -eq 'SUCCEEDED' -and $again.job.skippedCount -eq 1 -and $refreshed.job.status -eq 'SUCCEEDED' -and @($after.Body.data).Count -eq 6) ("skipped={0} refreshStatus={1} count={2}" -f $again.job.skippedCount, $refreshed.job.status, @($after.Body.data).Count)

# 7) 无 PDF 条目不产生批注
$noPdfKey = "ITEMN$suffix"
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $noPdfKey + '"]}')
$noPdfDetail = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$noPdfItem = @($noPdfDetail.items)[0]
$noPdfAnns = Send-Json -Method 'GET' -Path "/api/v1/papers/$($noPdfItem.paperId)/annotations" -Token $token
Check '无 PDF 条目不产生批注' ($noPdfDetail.job.status -eq 'SUCCEEDED' -and $noPdfItem.errorCode -eq 'NO_PDF' -and @($noPdfAnns.Body.data).Count -eq 0) ("code={0} annotations={1}" -f $noPdfItem.errorCode, @($noPdfAnns.Body.data).Count)

# 8) 清理
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token
$null = Send-Json -Method 'DELETE' -Path "/api/v1/zotero/connections/$connId" -Token $token

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
