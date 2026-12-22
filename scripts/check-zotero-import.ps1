# Zotero 文献与 PDF 导入（P1-3）接口自检
# 前置条件：后端以 ZOTERO_DEV_API_KEY_ENABLED=true 且 ZOTERO_API_BASE_URL 指向本地 mock 服务启动
#   node database/test-fixtures/zotero-mock-server.mjs 18089
# 使用动态条目（ITEMR/ITEMRD/ITEMN）保证脚本可重复运行，不受历史外部映射残留影响。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-zotero-import.ps1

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

function Wait-FileCompleted {
    param([long]$FileId, [string]$Token, [int]$TimeoutSec = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($r.Status -eq 200 -and $r.Body.data) {
            $st = $r.Body.data.processStatus
            if ($st -eq 'COMPLETED' -or $st -eq 'FAILED') { return $r.Body.data }
        }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

Write-Host '==== Zotero 导入任务自检 ====' -ForegroundColor Cyan

# 1) 临时账号与项目
$suffix = Get-Random -Minimum 10000 -Maximum 99999
$register = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "zimp$suffix@research.local"; password = 'Zimp@123456'; displayName = 'Zotero导入测试' }
$token = $register.Body.data.accessToken
if (-not $token) { Write-Host '注册临时账号失败' -ForegroundColor Red; exit 2 }
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检-Zotero导入'; description = 'P1-3 导入自检'; researchField = '人工智能' }
$projectId = $project.Body.data.id
$connect = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/api-key' -Token $token -Body @{ apiKey = 'mock-key-123' }
$connId = $connect.Body.data.id
Check '准备项目与连接' ($projectId -and $connId) ("projectId={0} connId={1}" -f $projectId, $connId)
if (-not $projectId -or -not $connId) { exit 2 }

# 2) 导入含 PDF 附件的动态条目 ITEMR
$mainKey = "ITEMR$suffix"
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $mainKey + '"],"includeAnnotations":true}')
$job1 = $start.Body.data.jobId
Check '创建导入任务' ($start.Status -eq 200 -and $job1 -and $start.Body.data.taskId) ("jobId={0} taskId={1}" -f $job1, $start.Body.data.taskId)
$detail1 = Wait-JobTerminal -JobId $job1 -Token $token
$item1 = @($detail1.items)[0]
Check '含 PDF 条目导入成功' ($null -ne $detail1 -and $detail1.job.status -eq 'SUCCEEDED' -and $detail1.job.totalItems -eq 1 -and $detail1.job.successCount -eq 1 -and $detail1.job.failedCount -eq 0) ("status={0} success={1} failed={2}" -f $detail1.job.status, $detail1.job.successCount, $detail1.job.failedCount)
Check '条目结果记录论文 ID' ($item1.status -eq 'SUCCEEDED' -and $item1.paperId) ("itemStatus={0} paperId={1}" -f $item1.status, $item1.paperId)

$paper1 = Send-Json -Method 'GET' -Path "/api/v1/papers/$($item1.paperId)" -Token $token
$paperFileId = $paper1.Body.data.fileId
# 标题可能被异步解析流程用 PDF 内嵌标题覆盖，因此只校验标题非空、DOI 与文件关联
Check '论文元数据与 PDF 关联' ($paper1.Status -eq 200 -and $paper1.Body.data.title -and $paper1.Body.data.doi -eq '10.1000/mock.2' -and $paperFileId) ("title={0} doi={1} fileId={2}" -f $paper1.Body.data.title, $paper1.Body.data.doi, $paperFileId)
$file1 = Wait-FileCompleted -FileId $paperFileId -Token $token
Check 'PDF 已复用解析流程并完成' ($null -ne $file1 -and $file1.processStatus -eq 'COMPLETED') ("processStatus={0} pages={1}" -f $file1.processStatus, $file1.pageCount)

# 3) 重复导入同一 Zotero 条目：幂等跳过
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $mainKey + '"]}')
$detail2 = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$item2 = @($detail2.items)[0]
Check '已映射条目幂等跳过' ($detail2.job.status -eq 'SUCCEEDED' -and $detail2.job.skippedCount -eq 1 -and $detail2.job.successCount -eq 0 -and $item2.errorCode -eq 'ALREADY_IMPORTED') ("skipped={0} code={1}" -f $detail2.job.skippedCount, $item2.errorCode)
$papers = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/papers`?pageNum=1&pageSize=20" -Token $token
Check '项目文献数量未重复增加' ($papers.Status -eq 200 -and $papers.Body.data.total -eq 1) ("total={0}" -f $papers.Body.data.total)

# 4) 疑似重复（ITEMRD 与 ITEMR 同标题/DOI）：默认跳过并提示，允许重复时可导入（无 PDF 提示）
$dupKey = "ITEMRD$suffix"
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $dupKey + '"]}')
$detail3 = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$item3 = @($detail3.items)[0]
Check '疑似重复条目提示不自动合并' ($detail3.job.status -eq 'SUCCEEDED' -and $detail3.job.skippedCount -eq 1 -and $item3.errorCode -eq 'DUPLICATE_SUSPECTED' -and $item3.errorMessage -like '*疑似与已导入论文*') ("skipped={0} code={1}" -f $detail3.job.skippedCount, $item3.errorCode)
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $dupKey + '"],"allowDuplicates":true}')
$detail4 = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$item4 = @($detail4.items)[0]
Check '允许重复后可导入（无 PDF 提示）' ($detail4.job.status -eq 'SUCCEEDED' -and $detail4.job.successCount -eq 1 -and $item4.status -eq 'SUCCEEDED' -and $item4.errorCode -eq 'NO_PDF') ("success={0} code={1}" -f $detail4.job.successCount, $item4.errorCode)

# 5) 无 PDF 条目：仅导入元数据
$noPdfKey = "ITEMN$suffix"
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["' + $noPdfKey + '"]}')
$detail5 = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
$item5 = @($detail5.items)[0]
Check '无 PDF 条目导入元数据' ($detail5.job.status -eq 'SUCCEEDED' -and $item5.status -eq 'SUCCEEDED' -and $item5.errorCode -eq 'NO_PDF') ("status={0} code={1}" -f $item5.status, $item5.errorCode)

# 6) 按 Collection 范围导入（COL1 两条：ITEM002 / ITEM003）
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"COLLECTION","collectionKey":"COL1"}')
$detail6 = Wait-JobTerminal -JobId $start.Body.data.jobId -Token $token
Check '按 Collection 范围导入' ($detail6.job.status -eq 'SUCCEEDED' -and $detail6.job.totalItems -eq 2 -and $detail6.job.processedItems -eq 2) ("total={0} processed={1} success={2} skipped={3}" -f $detail6.job.totalItems, $detail6.job.processedItems, $detail6.job.successCount, $detail6.job.skippedCount)

# 7) 失败条目与失败重试（ITEM999 在 mock 中不存在）
$start = Send-Json -Method 'POST' -Path "/api/v1/projects/$projectId/zotero/import" -Token $token -Body ('{"integrationId":' + $connId + ',"libraryType":"USER","libraryId":"12345","scopeType":"ITEMS","itemKeys":["ITEM999"]}')
$jobFail = $start.Body.data.jobId
$oldTaskId = $start.Body.data.taskId
$detail7 = Wait-JobTerminal -JobId $jobFail -Token $token
$item7 = @($detail7.items)[0]
Check '不存在条目记为失败并生成失败摘要' ($detail7.job.status -eq 'FAILED' -and $detail7.job.failedCount -eq 1 -and $item7.errorCode -eq 'ITEM_FETCH_FAILED' -and $detail7.job.errorSummary) ("status={0} code={1}" -f $detail7.job.status, $item7.errorCode)
$retry = Send-Json -Method 'POST' -Path "/api/v1/zotero/import-jobs/$jobFail/retry-failed" -Token $token
Check '重试失败条目重新投递任务' ($retry.Status -eq 200 -and $retry.Body.data.status -eq 'PENDING' -and $retry.Body.data.taskId -ne $oldTaskId) ("status={0} newTaskId={1}" -f $retry.Body.data.status, $retry.Body.data.taskId)
$detail8 = Wait-JobTerminal -JobId $jobFail -Token $token
Check '重试后再次失败仍保留失败明细' ($null -ne $detail8 -and $detail8.job.status -eq 'FAILED' -and $detail8.job.failedCount -eq 1) ("status={0} failed={1}" -f $detail8.job.status, $detail8.job.failedCount)

# 8) 已完成任务不可取消；越权访问批次被拒
$cancelDone = Send-Json -Method 'POST' -Path "/api/v1/zotero/import-jobs/$job1/cancel" -Token $token
Check '已完成任务不可取消' ($cancelDone.Status -eq 409 -and $cancelDone.Body.code -eq 40900) ("status={0} code={1}" -f $cancelDone.Status, $cancelDone.Body.code)
$suffix2 = Get-Random -Minimum 10000 -Maximum 99999
$other = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "zimp$suffix2@research.local"; password = 'Zimp@123456'; displayName = '越权测试' }
$otherToken = $other.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/zotero/import-jobs/$job1" -Token $otherToken
Check '越权访问导入批次被拒' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0} code={1}" -f $forbidden.Status, $forbidden.Body.code)

# 9) 清理：删除测试项目与连接
$null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token
$null = Send-Json -Method 'DELETE' -Path "/api/v1/zotero/connections/$connId" -Token $token

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
