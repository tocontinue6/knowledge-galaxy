# 认证链路端到端自检（切片 1 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-auth.ps1
# 退出码：0=全部通过，1=有失败项，2=服务未就绪

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$Email = 'demo@research.local',
    [string]$Password = 'Demo@123456'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(20)
$failures = 0

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 6 -Compress
        $content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, 'application/json')
        $request.Content = $content
    }
    $response = $client.SendAsync($request).Result
    $text = $response.Content.ReadAsStringAsync().Result
    $parsed = $null
    if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
    return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text }
}

function Check {
    param([string]$Name, [bool]$Passed, [string]$Detail)
    if ($Passed) {
        Write-Host ("  PASS  {0}  {1}" -f $Name, $Detail) -ForegroundColor Green
    } else {
        Write-Host ("  FAIL  {0}  {1}" -f $Name, $Detail) -ForegroundColor Red
        $script:failures++
    }
}

Write-Host '==== 认证链路自检 ====' -ForegroundColor Cyan

# 0) 服务就绪
$ready = $false
for ($i = 0; $i -lt 20; $i++) {
    try {
        $health = Send-Json -Method 'GET' -Path '/actuator/health'
        if ($health.Status -eq 200) { $ready = $true; break }
    } catch { }
    Start-Sleep -Seconds 2
}
if (-not $ready) { Write-Host '服务未就绪，请先启动后端' -ForegroundColor Red; exit 2 }
Check '服务就绪' $true 'health=200'

# 1) 未登录访问受保护资源 -> 401 + 40100
$unauth = Send-Json -Method 'GET' -Path '/api/v1/projects'
Check '未登录返回 JSON 401' ($unauth.Status -eq 401 -and $unauth.Body.code -eq 40100) ("status={0} code={1}" -f $unauth.Status, $unauth.Body.code)

# 2) 错误密码 -> 40101
$badLogin = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $Email; password = 'wrong-password' }
Check '错误密码返回 40101' ($badLogin.Status -eq 401 -and $badLogin.Body.code -eq 40101) ("status={0} code={1}" -f $badLogin.Status, $badLogin.Body.code)

# 3) 参数校验 -> 40001
$badRegister = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = 'not-an-email'; password = '123'; displayName = '' }
Check '参数校验返回 40001' ($badRegister.Status -eq 400 -and $badRegister.Body.code -eq 40001) ("status={0} code={1}" -f $badRegister.Status, $badRegister.Body.code)

# 4) 登录成功
$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $Email; password = $Password }
$access = $login.Body.data.accessToken
$refresh = $login.Body.data.refreshToken
Check '登录成功并下发令牌' ($login.Status -eq 200 -and $access -and $refresh) ("status={0} expiresIn={1}" -f $login.Status, $login.Body.data.expiresIn)

# 5) 带令牌访问 /users/me
$me = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token $access
Check '带令牌访问 /users/me' ($me.Status -eq 200 -and $me.Body.data.email -eq $Email) ("status={0} role={1}" -f $me.Status, $me.Body.data.role)

# 6) 刷新令牌轮换
$refreshed = Send-Json -Method 'POST' -Path '/api/v1/auth/refresh' -Body @{ refreshToken = $refresh }
$newAccess = $refreshed.Body.data.accessToken
$newRefresh = $refreshed.Body.data.refreshToken
Check '刷新令牌成功' ($refreshed.Status -eq 200 -and $newAccess -and $newRefresh -and $newRefresh -ne $refresh) ("status={0} rotated={1}" -f $refreshed.Status, ($newRefresh -ne $refresh))

# 7) 旧刷新令牌不可复用
$reuse = Send-Json -Method 'POST' -Path '/api/v1/auth/refresh' -Body @{ refreshToken = $refresh }
Check '旧刷新令牌已失效' ($reuse.Status -eq 401) ("status={0} code={1}" -f $reuse.Status, $reuse.Body.code)

# 8) 登出后访问令牌立即失效
$logout = Send-Json -Method 'POST' -Path '/api/v1/auth/logout' -Body @{ refreshToken = $newRefresh } -Token $newAccess
Check '登出成功' ($logout.Status -eq 200) ("status={0}" -f $logout.Status)

$afterLogout = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token $newAccess
Check '登出后同一令牌失效' ($afterLogout.Status -eq 401) ("status={0} code={1}" -f $afterLogout.Status, $afterLogout.Body.code)

# 9) 刷新令牌在登出后也失效
$refreshAfterLogout = Send-Json -Method 'POST' -Path '/api/v1/auth/refresh' -Body @{ refreshToken = $newRefresh }
Check '登出后刷新令牌失效' ($refreshAfterLogout.Status -eq 401) ("status={0}" -f $refreshAfterLogout.Status)

Write-Host ''
if ($failures -eq 0) {
    Write-Host '==== 全部通过 ====' -ForegroundColor Green
    exit 0
}
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
