# Zotero 文献库只读浏览（P1-2）接口自检
# 前置条件：后端以 ZOTERO_DEV_API_KEY_ENABLED=true 且 ZOTERO_API_BASE_URL 指向本地 mock 服务启动
#   node database/test-fixtures/zotero-mock-server.mjs 18089
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-zotero-library.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(30)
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

Write-Host '==== Zotero 文献库浏览自检 ====' -ForegroundColor Cyan

# 1) 未登录保护
$unauth = Send-Json -Method 'GET' -Path '/api/v1/zotero/library?integrationId=1'
Check '未登录访问文献库被拒' ($unauth.Status -eq 401 -and $unauth.Body.code -eq 40100) ("status={0} code={1}" -f $unauth.Status, $unauth.Body.code)

# 2) 临时账号登录并建立 API Key 连接（mock Zotero）
$suffix = Get-Random -Minimum 10000 -Maximum 99999
$register = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "zlib$suffix@research.local"; password = 'Zlib@123456'; displayName = 'Zotero库测试' }
$token = $register.Body.data.accessToken
if (-not $token) { Write-Host '注册临时账号失败' -ForegroundColor Red; exit 2 }

$connections = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections' -Token $token
Check '开发期 API Key 开关已开启' ($connections.Status -eq 200 -and $connections.Body.data.devApiKeyEnabled -eq $true) ("devApiKeyEnabled={0}" -f $connections.Body.data.devApiKeyEnabled)

$connect = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/api-key' -Token $token -Body @{ apiKey = 'mock-key-123' }
$connId = $connect.Body.data.id
Check 'API Key 连接成功' ($connect.Status -eq 200 -and $connId -and $connect.Body.data.externalUserId -eq '12345' -and $connect.Body.data.externalUsername -eq 'mockuser' -and $connect.Body.data.credentialType -eq 'API_KEY' -and $connect.Body.data.status -eq 'ACTIVE') ("status={0} id={1} scope={2}" -f $connect.Status, $connId, $connect.Body.data.permissionScope)
if (-not $connId) { exit 2 }

# 3) 文献库列表（个人 + 群组）
$libraries = Send-Json -Method 'GET' -Path "/api/v1/zotero/library?integrationId=$connId" -Token $token
$libList = @($libraries.Body.data.libraries)
$hasUser = ($libList | Where-Object { $_.libraryType -eq 'USER' -and $_.libraryId -eq '12345' -and $_.name -eq 'mockuser' }) -ne $null
$hasGroup = ($libList | Where-Object { $_.libraryType -eq 'GROUP' -and $_.libraryId -eq '678' -and $_.name -eq '研究小组' }) -ne $null
Check '文献库列表含个人与群组' ($libraries.Status -eq 200 -and $libList.Count -eq 2 -and $hasUser -and $hasGroup) ("count={0}" -f $libList.Count)

# 4) Collection（mock 首次返回 429，验证重试后成功）
$collections = Send-Json -Method 'GET' -Path "/api/v1/zotero/collections?integrationId=$connId&libraryType=USER&libraryId=12345" -Token $token
$colList = @($collections.Body.data)
$col1 = $colList | Where-Object { $_.key -eq 'COL1' } | Select-Object -First 1
$col2 = $colList | Where-Object { $_.key -eq 'COL2' } | Select-Object -First 1
Check '429 重试后 Collection 读取成功' ($collections.Status -eq 200 -and $colList.Count -eq 2 -and $col1.name -eq '机器学习' -and $null -eq $col1.parentKey -and $col2.parentKey -eq 'COL1') ("count={0} status={1}" -f $colList.Count, $collections.Status)

# 5) 条目分页（mock 共 30 条，其中 1 条 note 被过滤）
$page1 = Send-Json -Method 'GET' -Path "/api/v1/zotero/items?integrationId=$connId&libraryType=USER&libraryId=12345&page=1&pageSize=10" -Token $token
$items1 = @($page1.Body.data.items)
$page2 = Send-Json -Method 'GET' -Path "/api/v1/zotero/items?integrationId=$connId&libraryType=USER&libraryId=12345&page=2&pageSize=10" -Token $token
$items2 = @($page2.Body.data.items)
Check '条目分页与总数正确' ($page1.Status -eq 200 -and $page1.Body.data.total -eq 30 -and $items1.Count -eq 9 -and $items1[0].key -eq 'ITEM002' -and $items1[0].title -eq 'Mock 论文 2') ("total={0} page1={1} first={2}" -f $page1.Body.data.total, $items1.Count, $items1[0].key)
Check '第二页内容不重复' ($items2.Count -eq 10 -and $items2[0].key -eq 'ITEM011' -and $items2[0].year -eq '2011') ("page2={0} first={1} year={2}" -f $items2.Count, $items2[0].key, $items2[0].year)

# 6) 按 Collection 过滤
$byCollection = Send-Json -Method 'GET' -Path "/api/v1/zotero/items?integrationId=$connId&libraryType=USER&libraryId=12345&collectionKey=COL1" -Token $token
$colItems = @($byCollection.Body.data.items)
$conf = $colItems | Where-Object { $_.key -eq 'ITEM003' } | Select-Object -First 1
Check '按 Collection 过滤条目' ($byCollection.Status -eq 200 -and $colItems.Count -eq 2 -and $conf.itemType -eq 'conferencePaper' -and $conf.title -eq 'Mock 会议论文 3' -and $conf.creators -contains 'Research Group') ("count={0} title={1}" -f $colItems.Count, $conf.title)

# 7) 条目详情（附件 + 批注摘要）
$detail = Send-Json -Method 'GET' -Path "/api/v1/zotero/items/ITEM002?integrationId=$connId&libraryType=USER&libraryId=12345" -Token $token
$attachments = @($detail.Body.data.attachments)
Check '条目详情含附件与批注摘要' ($detail.Status -eq 200 -and $detail.Body.data.item.title -eq 'Mock 论文 2' -and $attachments.Count -eq 1 -and $attachments[0].contentType -eq 'application/pdf' -and $detail.Body.data.annotationCount -eq 6) ("attachments={0} annotations={1}" -f $attachments.Count, $detail.Body.data.annotationCount)

# 8) 越权与参数校验
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/zotero/collections?integrationId=$connId&libraryType=USER&libraryId=99999" -Token $token
Check '访问非本人个人文献库被拒' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0} code={1}" -f $forbidden.Status, $forbidden.Body.code)
$notConnected = Send-Json -Method 'GET' -Path '/api/v1/zotero/library?integrationId=999999' -Token $token
Check '不存在的连接返回未连接' ($notConnected.Status -eq 422 -and $notConnected.Body.code -eq 42220) ("status={0} code={1}" -f $notConnected.Status, $notConnected.Body.code)
$badType = Send-Json -Method 'GET' -Path "/api/v1/zotero/collections?integrationId=$connId&libraryType=BAD&libraryId=12345" -Token $token
Check '非法文献库类型被拒' ($badType.Status -eq 400 -and $badType.Body.code -eq 40000) ("status={0} code={1}" -f $badType.Status, $badType.Body.code)

# 9) 清理：断开连接
$disconnect = Send-Json -Method 'DELETE' -Path "/api/v1/zotero/connections/$connId" -Token $token
$after = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections' -Token $token
$revoked = @($after.Body.data.connections) | Where-Object { $_.id -eq $connId } | Select-Object -First 1
Check '断开连接后状态为 REVOKED' ($disconnect.Status -eq 200 -and $revoked.status -eq 'REVOKED') ("status={0}" -f $revoked.status)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
