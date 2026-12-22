# Zotero 身份与连接授权（P1-1）接口自检
# 说明：未配置 Zotero OAuth 应用凭证时，授权发起入口应返回可读的业务错误；本脚本不发起真实 Zotero 外部请求。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-zotero-auth.ps1

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$handler = New-Object System.Net.Http.HttpClientHandler
$handler.AllowAutoRedirect = $false
$client = New-Object System.Net.Http.HttpClient($handler)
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
    $location = $null
    if ($response.Headers.Location) { $location = $response.Headers.Location.ToString() }
    return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text; Location = $location }
}

function Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    if ($Passed) { Write-Host ("  PASS  {0}  {1}" -f $Name, $Detail) -ForegroundColor Green }
    else { Write-Host ("  FAIL  {0}  {1}" -f $Name, $Detail) -ForegroundColor Red; $script:failures++ }
}

Write-Host '==== Zotero 身份与连接授权自检 ====' -ForegroundColor Cyan

# 1) 匿名访问保护
$unauth = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections'
Check '未登录访问连接列表被拒' ($unauth.Status -eq 401 -and $unauth.Body.code -eq 40100) ("status={0} code={1}" -f $unauth.Status, $unauth.Body.code)
$bindUnauth = Send-Json -Method 'POST' -Path '/api/v1/auth/zotero/bind'
Check '未登录绑定 Zotero 身份被拒' ($bindUnauth.Status -eq 401 -and $bindUnauth.Body.code -eq 40100) ("status={0} code={1}" -f $bindUnauth.Status, $bindUnauth.Body.code)

# 2) 登录 demo 账号
$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败：demo 账号不可用' -ForegroundColor Red; exit 2 }

# 3) 连接列表与登录方式
$connections = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections' -Token $token
$connCount = @($connections.Body.data.connections).Count
Check '连接列表可读取且默认无连接' ($connections.Status -eq 200 -and $connCount -ge 0 -and $null -ne $connections.Body.data.devApiKeyEnabled) ("status={0} count={1} devApiKey={2}" -f $connections.Status, $connCount, $connections.Body.data.devApiKeyEnabled)
$identities = Send-Json -Method 'GET' -Path '/api/v1/auth/zotero/identities' -Token $token
Check '登录方式概览可读取' ($identities.Status -eq 200 -and $identities.Body.data.hasPassword -eq $true -and $identities.Body.data.hasEmail -eq $true) ("hasPassword={0} hasEmail={1}" -f $identities.Body.data.hasPassword, $identities.Body.data.hasEmail)

# 4) 授权入口在未配置 OAuth 应用凭证时返回可读业务错误
$authorize = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/authorize' -Token $token -Body '{}'
Check '连接授权入口返回业务错误' ($authorize.Status -eq 422 -and $authorize.Body.code -eq 42221) ("status={0} code={1} message={2}" -f $authorize.Status, $authorize.Body.code, $authorize.Body.message)
$loginAuthorize = Send-Json -Method 'GET' -Path '/api/v1/auth/zotero/authorize'
Check 'Zotero 登录发起返回业务错误' ($loginAuthorize.Status -eq 422 -and $loginAuthorize.Body.code -eq 42221) ("status={0} code={1}" -f $loginAuthorize.Status, $loginAuthorize.Body.code)

# 5) 开发 API Key 入口：默认关闭时拒绝；Mock 冒烟环境开启时可用（连接后立即断开）
$devEnabled = [bool]$connections.Body.data.devApiKeyEnabled
$apiKey = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/api-key' -Token $token -Body @{ apiKey = 'fake-key' }
if (-not $devEnabled) {
    Check '默认关闭 API Key 连接入口' ($apiKey.Status -eq 403 -and $apiKey.Body.code -eq 40300) ("status={0} code={1}" -f $apiKey.Status, $apiKey.Body.code)
} else {
    $apiKeyConnId = $apiKey.Body.data.id
    $apiKeyRevoke = $null
    if ($apiKeyConnId) {
        $apiKeyRevoke = Send-Json -Method 'DELETE' -Path "/api/v1/zotero/connections/$apiKeyConnId" -Token $token
    }
    Check '开启时 API Key 连接入口可用' ($apiKey.Status -eq 200 -and $apiKeyConnId -and $apiKeyRevoke.Status -eq 200) ("status={0} connId={1} revoke={2}" -f $apiKey.Status, $apiKeyConnId, $apiKeyRevoke.Status)
}

# 6) 登录换取码一次性校验
$exchange = Send-Json -Method 'POST' -Path '/api/v1/auth/zotero/exchange' -Body @{ code = 'invalid-code' }
Check '无效换取码被拒' ($exchange.Status -eq 422 -and $exchange.Body.code -eq 42221) ("status={0} code={1}" -f $exchange.Status, $exchange.Body.code)

# 7) 统一回调匿名可访问且失败跳回登录页
$callback = Send-Json -Method 'GET' -Path '/api/v1/zotero/oauth/callback?state=invalid&oauth_token=x&oauth_verifier=y'
Check '回调匿名可访问并跳转登录页' ($callback.Status -eq 302 -and $callback.Location -like '*/auth/login?zotero=error*') ("status={0} location={1}" -f $callback.Status, $callback.Location)

# 8) 断开不存在的连接
$revoke = Send-Json -Method 'DELETE' -Path '/api/v1/zotero/connections/999999' -Token $token
Check '断开不存在的连接返回 404' ($revoke.Status -eq 404 -and $revoke.Body.code -eq 40400) ("status={0} code={1}" -f $revoke.Status, $revoke.Body.code)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
