# 第三方登录协议自检：Zotero OAuth 1.0a / Google OAuth2 / GitHub OAuth2 / 邮箱验证码登录
# 说明：脚本自动启动本地 OAuth Mock（18090）与后端（8080，Mock 凭证配置），验证完成后停止并恢复常规配置后端。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-auth-oauth.ps1

param(
    [int]$MockPort = 18090,
    [int]$BackendPort = 8080,
    [switch]$SkipStart,
    [switch]$NoRestore
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$repoRoot = Split-Path -Parent $PSScriptRoot
$BaseUrl = "http://127.0.0.1:$BackendPort"
$failures = 0
$startedMockPid = $null
$startedBackendPid = $null

$mockEnvKeys = @(
    'ZOTERO_CLIENT_KEY', 'ZOTERO_CLIENT_SECRET', 'ZOTERO_OAUTH_BASE_URL', 'ZOTERO_API_BASE_URL',
    'ZOTERO_OAUTH_CALLBACK_URL',
    'GOOGLE_CLIENT_ID', 'GOOGLE_CLIENT_SECRET', 'GOOGLE_AUTHORIZE_URL', 'GOOGLE_TOKEN_URL',
    'GOOGLE_USERINFO_URL', 'GOOGLE_REDIRECT_URI',
    'GITHUB_CLIENT_ID', 'GITHUB_CLIENT_SECRET', 'GITHUB_AUTHORIZE_URL', 'GITHUB_TOKEN_URL',
    'GITHUB_USERINFO_URL', 'GITHUB_EMAILS_URL', 'GITHUB_REDIRECT_URI',
    'MAIL_DEBUG_CODE'
)

$handler = New-Object System.Net.Http.HttpClientHandler
$handler.AllowAutoRedirect = $false
$client = New-Object System.Net.Http.HttpClient($handler)
$client.Timeout = [TimeSpan]::FromSeconds(30)

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $url = $Path
    if ($Path -notmatch '^https?://') { $url = "$BaseUrl$Path" }
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), $url)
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

function Get-QueryValue {
    param([string]$Url, [string]$Key)
    if (-not $Url) { return $null }
    $pattern = '[?&]' + [regex]::Escape($Key) + '=([^&]+)'
    $match = [regex]::Match($Url, $pattern)
    if (-not $match.Success) { return $null }
    return [System.Uri]::UnescapeDataString($match.Groups[1].Value)
}

function Test-PortListen {
    param([int]$Port)
    $conns = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    return @($conns).Count -gt 0
}

function Wait-Port {
    param([int]$Port, [int]$TimeoutSec)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (Test-PortListen -Port $Port) { return $true }
        Start-Sleep -Milliseconds 500
    }
    return $false
}

function Wait-PortClosed {
    param([int]$Port, [int]$TimeoutSec)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (-not (Test-PortListen -Port $Port)) { return $true }
        Start-Sleep -Milliseconds 500
    }
    return $false
}

function Wait-Health {
    param([int]$Port, [int]$TimeoutSec)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        try {
            $r = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/actuator/health" -TimeoutSec 3 -ErrorAction Stop
            if ($r.status -eq 'UP') { return $true }
        } catch { }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Stop-ProcessQuiet {
    param([int]$ProcessId)
    try { Stop-Process -Id $ProcessId -Force -ErrorAction SilentlyContinue } catch { }
}

function Stop-PortListener {
    param([int]$Port)
    $conns = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    foreach ($conn in @($conns)) {
        $ownerPid = [int]$conn.OwningProcess
        if ($ownerPid -gt 0) { Stop-ProcessQuiet -ProcessId $ownerPid }
    }
}

function Set-MockEnv {
    $env:ZOTERO_CLIENT_KEY = 'mock-zotero-key'
    $env:ZOTERO_CLIENT_SECRET = 'mock-zotero-secret'
    $env:ZOTERO_OAUTH_BASE_URL = "http://127.0.0.1:$MockPort"
    $env:ZOTERO_API_BASE_URL = "http://127.0.0.1:$MockPort"
    $env:ZOTERO_OAUTH_CALLBACK_URL = "http://127.0.0.1:$BackendPort/api/v1/zotero/oauth/callback"
    $env:GOOGLE_CLIENT_ID = 'mock-google-client'
    $env:GOOGLE_CLIENT_SECRET = 'mock-google-secret'
    $env:GOOGLE_AUTHORIZE_URL = "http://127.0.0.1:$MockPort/google/authorize"
    $env:GOOGLE_TOKEN_URL = "http://127.0.0.1:$MockPort/google/token"
    $env:GOOGLE_USERINFO_URL = "http://127.0.0.1:$MockPort/google/userinfo"
    $env:GOOGLE_REDIRECT_URI = "http://127.0.0.1:$BackendPort/api/v1/auth/oauth/google/callback"
    $env:GITHUB_CLIENT_ID = 'mock-github-client'
    $env:GITHUB_CLIENT_SECRET = 'mock-github-secret'
    $env:GITHUB_AUTHORIZE_URL = "http://127.0.0.1:$MockPort/github/authorize"
    $env:GITHUB_TOKEN_URL = "http://127.0.0.1:$MockPort/github/token"
    $env:GITHUB_USERINFO_URL = "http://127.0.0.1:$MockPort/github/user"
    $env:GITHUB_EMAILS_URL = "http://127.0.0.1:$MockPort/github/user/emails"
    $env:GITHUB_REDIRECT_URI = "http://127.0.0.1:$BackendPort/api/v1/auth/oauth/github/callback"
    $env:MAIL_DEBUG_CODE = 'true'
}

function Clear-MockEnv {
    foreach ($key in $mockEnvKeys) {
        Remove-Item "Env:$key" -ErrorAction SilentlyContinue
    }
}

function Start-MockService {
    $node = (Get-Command node -ErrorAction Stop).Source
    $proc = Start-Process -FilePath $node `
        -ArgumentList @('database\test-fixtures\oauth-mock-server.mjs', "$MockPort") `
        -WorkingDirectory $repoRoot -WindowStyle Hidden -PassThru
    if (-not (Wait-Port -Port $MockPort -TimeoutSec 20)) {
        Stop-ProcessQuiet -ProcessId $proc.Id
        throw "OAuth Mock 启动失败（端口 $MockPort）"
    }
    return [int]$proc.Id
}

function Start-BackendService {
    $jar = Join-Path $repoRoot 'backend\target\research-os-0.1.0-SNAPSHOT.jar'
    if (-not (Test-Path $jar)) {
        throw "未找到后端构建产物：$jar，请先在 backend 目录执行 mvn -DskipTests package"
    }
    $proc = Start-Process -FilePath 'java' `
        -ArgumentList @('-jar', $jar, "--server.port=$BackendPort") `
        -WorkingDirectory $repoRoot -WindowStyle Hidden -PassThru
    if (-not (Wait-Health -Port $BackendPort -TimeoutSec 180)) {
        Stop-ProcessQuiet -ProcessId $proc.Id
        throw "后端启动失败（端口 $BackendPort）"
    }
    # 以实际监听端口的进程为准，避免包装/子进程导致停止时误杀
    $listener = Get-NetTCPConnection -LocalPort $BackendPort -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($listener) { return [int]$listener.OwningProcess }
    return [int]$proc.Id
}

Write-Host '==== 第三方登录协议自检（Zotero / Google / GitHub / 邮箱验证码） ====' -ForegroundColor Cyan
try {
    if (-not $SkipStart) {
        if (Test-PortListen -Port $BackendPort) {
            Write-Host ("停止端口 {0} 上已有后端进程..." -f $BackendPort) -ForegroundColor Yellow
            Stop-PortListener -Port $BackendPort
            Start-Sleep -Seconds 2
        }
        if (Test-PortListen -Port $MockPort) {
            Stop-PortListener -Port $MockPort
            Start-Sleep -Milliseconds 500
        }
        Write-Host ("启动 OAuth Mock（端口 {0}）..." -f $MockPort)
        $startedMockPid = Start-MockService
        Set-MockEnv
        Write-Host ("启动后端（端口 {0}，OAuth Mock 配置）..." -f $BackendPort)
        $startedBackendPid = Start-BackendService
    } else {
        if (-not (Test-PortListen -Port $MockPort)) { throw "OAuth Mock 未在端口 $MockPort 运行" }
        if (-not (Test-PortListen -Port $BackendPort)) { throw "后端未在端口 $BackendPort 运行" }
    }

    # 1) 登录方式可用性
    $providers = Send-Json -Method 'GET' -Path '/api/v1/auth/providers'
    $p = $providers.Body.data
    Check '登录方式可用性全部开启' ($providers.Status -eq 200 -and $p.emailCode -eq $true -and $p.zotero -eq $true -and $p.google -eq $true -and $p.github -eq $true) ("emailCode={0} zotero={1} google={2} github={3}" -f $p.emailCode, $p.zotero, $p.google, $p.github)

    # 2) 邮箱验证码登录（未注册邮箱自动建号）
    $stamp = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $email = "email.login.$stamp@example.com"
    $send = Send-Json -Method 'POST' -Path '/api/v1/auth/email-code/send' -Body @{ email = $email }
    $code = $send.Body.data.debugCode
    Check '邮箱验证码发送成功' ($send.Status -eq 200 -and $code -match '^\d{6}$') ("status={0} code={1}" -f $send.Status, $code)
    $resend = Send-Json -Method 'POST' -Path '/api/v1/auth/email-code/send' -Body @{ email = $email }
    Check '重发节流不回传验证码' ($resend.Status -eq 200 -and $null -eq $resend.Body.data.debugCode) ("status={0} debugCode={1}" -f $resend.Status, $resend.Body.data.debugCode)
    $wrong = if ($code -eq '000000') { '111111' } else { '000000' }
    $badLogin = Send-Json -Method 'POST' -Path '/api/v1/auth/email-code/login' -Body @{ email = $email; code = $wrong }
    Check '错误验证码登录被拒' ($badLogin.Status -eq 400 -and $badLogin.Body.code -eq 40000) ("status={0} code={1}" -f $badLogin.Status, $badLogin.Body.code)
    $okLogin = Send-Json -Method 'POST' -Path '/api/v1/auth/email-code/login' -Body @{ email = $email; code = $code }
    $emailToken = $okLogin.Body.data.accessToken
    Check '邮箱验证码登录并自动建号' ($okLogin.Status -eq 200 -and $emailToken -and $okLogin.Body.data.user.email -eq $email) ("status={0} email={1}" -f $okLogin.Status, $okLogin.Body.data.user.email)

    # 3) 登录 demo 账号（后续绑定与 Zotero 连接使用）
    $demoLogin = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
    $demoToken = $demoLogin.Body.data.accessToken
    if (-not $demoToken) { throw 'demo 账号登录失败' }

    # 4) Google 绑定与解绑（在 Google 登录建号前执行，避免身份归属冲突）
    $bind = Send-Json -Method 'POST' -Path '/api/v1/auth/oauth/google/bind' -Token $demoToken
    $bindUrl = $bind.Body.data.authorizeUrl
    Check '发起 Google 绑定返回授权地址' ($bind.Status -eq 200 -and $bindUrl -like "*127.0.0.1:$MockPort/google/authorize*") ("status={0} url={1}" -f $bind.Status, $bindUrl)
    $bindAuthorize = Send-Json -Method 'GET' -Path $bindUrl
    $bindCallback = Send-Json -Method 'GET' -Path $bindAuthorize.Location
    Check 'Google 绑定回调跳回安全设置' ($bindCallback.Status -eq 302 -and $bindCallback.Location -like '*/settings/security?oauth=bound*') ("status={0} location={1}" -f $bindCallback.Status, $bindCallback.Location)
    $demoIdentities = Send-Json -Method 'GET' -Path '/api/v1/auth/identities' -Token $demoToken
    $googleBound = @($demoIdentities.Body.data.identities | Where-Object { $_.provider -eq 'GOOGLE' }).Count -gt 0
    Check '绑定后身份列表包含 GOOGLE' ($demoIdentities.Status -eq 200 -and $googleBound) ("status={0} bound={1}" -f $demoIdentities.Status, $googleBound)
    $unbind = Send-Json -Method 'DELETE' -Path '/api/v1/auth/identities/GOOGLE' -Token $demoToken
    $demoIdentities2 = Send-Json -Method 'GET' -Path '/api/v1/auth/identities' -Token $demoToken
    $googleLeft = @($demoIdentities2.Body.data.identities | Where-Object { $_.provider -eq 'GOOGLE' }).Count
    Check '解绑 GOOGLE 成功' ($unbind.Status -eq 200 -and $googleLeft -eq 0) ("status={0} left={1}" -f $unbind.Status, $googleLeft)

    # 5) Zotero OAuth 1.0a 登录（identity=1，回调不带 state）
    $zAuth = Send-Json -Method 'GET' -Path '/api/v1/auth/zotero/authorize'
    $zUrl = $zAuth.Body.data.authorizeUrl
    Check 'Zotero 登录授权地址含 identity=1' ($zAuth.Status -eq 200 -and $zUrl -like "*127.0.0.1:$MockPort/oauth/authorize*" -and $zUrl -like '*identity=1*' -and $zUrl -like '*oauth_token=*') ("status={0} url={1}" -f $zAuth.Status, $zUrl)
    $zAuthorize = Send-Json -Method 'GET' -Path $zUrl
    Check 'Zotero 授权页跳转回调地址' ($zAuthorize.Status -eq 302 -and $zAuthorize.Location -like "$BaseUrl/api/v1/zotero/oauth/callback*") ("status={0} location={1}" -f $zAuthorize.Status, $zAuthorize.Location)
    $zCallback = Send-Json -Method 'GET' -Path $zAuthorize.Location
    Check 'Zotero 回调跳回前端换取页' ($zCallback.Status -eq 302 -and $zCallback.Location -like '*/auth/zotero/callback?code=*') ("status={0} location={1}" -f $zCallback.Status, $zCallback.Location)
    $zCode = Get-QueryValue -Url $zCallback.Location -Key 'code'
    $zExchange = Send-Json -Method 'POST' -Path '/api/v1/auth/zotero/exchange' -Body @{ code = $zCode }
    $zToken = $zExchange.Body.data.accessToken
    Check 'Zotero 登录换取令牌成功' ($zExchange.Status -eq 200 -and $zToken) ("status={0} userId={1}" -f $zExchange.Status, $zExchange.Body.data.user.id)
    $zIdentities = Send-Json -Method 'GET' -Path '/api/v1/auth/identities' -Token $zToken
    $hasZotero = @($zIdentities.Body.data.identities | Where-Object { $_.provider -eq 'ZOTERO' }).Count -gt 0
    Check 'Zotero 登录身份已写入且无邮箱' ($zIdentities.Status -eq 200 -and $hasZotero -and $zIdentities.Body.data.hasEmail -eq $false) ("status={0} hasZotero={1} hasEmail={2}" -f $zIdentities.Status, $hasZotero, $zIdentities.Body.data.hasEmail)
    $zUnbind = Send-Json -Method 'DELETE' -Path '/api/v1/auth/identities/ZOTERO' -Token $zToken
    Check '无邮箱且仅剩 Zotero 身份时禁止解绑' ($zUnbind.Status -eq 422 -and $zUnbind.Body.code -eq 42200) ("status={0} code={1}" -f $zUnbind.Status, $zUnbind.Body.code)
    $zReuse = Send-Json -Method 'POST' -Path '/api/v1/auth/zotero/exchange' -Body @{ code = $zCode }
    Check 'Zotero 换取码一次性' ($zReuse.Status -eq 422 -and $zReuse.Body.code -eq 42221) ("status={0} code={1}" -f $zReuse.Status, $zReuse.Body.code)

    # 6) Google OAuth2 登录（重复登录复用同一账号）
    $gAuth = Send-Json -Method 'GET' -Path '/api/v1/auth/oauth/google/authorize'
    $gUrl = $gAuth.Body.data.authorizeUrl
    Check '发起 Google 登录返回授权地址' ($gAuth.Status -eq 200 -and $gUrl -like "*127.0.0.1:$MockPort/google/authorize*") ("status={0} url={1}" -f $gAuth.Status, $gUrl)
    $gAuthorize = Send-Json -Method 'GET' -Path $gUrl
    Check 'Google 授权页跳转后端回调' ($gAuthorize.Status -eq 302 -and $gAuthorize.Location -like "$BaseUrl/api/v1/auth/oauth/google/callback*") ("status={0} location={1}" -f $gAuthorize.Status, $gAuthorize.Location)
    $gCallback = Send-Json -Method 'GET' -Path $gAuthorize.Location
    Check 'Google 回调跳回前端换取页' ($gCallback.Status -eq 302 -and $gCallback.Location -like '*/auth/oauth/callback?code=*&provider=google*') ("status={0} location={1}" -f $gCallback.Status, $gCallback.Location)
    $gCode = Get-QueryValue -Url $gCallback.Location -Key 'code'
    $gExchange = Send-Json -Method 'POST' -Path '/api/v1/auth/oauth/exchange' -Body @{ code = $gCode }
    $gUserId = $gExchange.Body.data.user.id
    $gToken = $gExchange.Body.data.accessToken
    Check 'Google 登录换取令牌并带出邮箱' ($gExchange.Status -eq 200 -and $gToken -and $gExchange.Body.data.user.email -eq 'google.user@example.com') ("status={0} email={1}" -f $gExchange.Status, $gExchange.Body.data.user.email)
    $gMe = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token $gToken
    Check 'Google 登录令牌可访问用户资料' ($gMe.Status -eq 200 -and $gMe.Body.data.email -eq 'google.user@example.com') ("status={0} email={1}" -f $gMe.Status, $gMe.Body.data.email)
    $gAuth2 = Send-Json -Method 'GET' -Path '/api/v1/auth/oauth/google/authorize'
    $gAuthorize2 = Send-Json -Method 'GET' -Path $gAuth2.Body.data.authorizeUrl
    $gCallback2 = Send-Json -Method 'GET' -Path $gAuthorize2.Location
    $gCode2 = Get-QueryValue -Url $gCallback2.Location -Key 'code'
    $gExchange2 = Send-Json -Method 'POST' -Path '/api/v1/auth/oauth/exchange' -Body @{ code = $gCode2 }
    Check '同一 Google 账号再次登录复用账号' ($gExchange2.Status -eq 200 -and $gExchange2.Body.data.user.id -eq $gUserId) ("first={0} second={1}" -f $gUserId, $gExchange2.Body.data.user.id)

    # 7) GitHub OAuth2 登录（邮箱来自 /user/emails 的 primary + verified）
    $hAuth = Send-Json -Method 'GET' -Path '/api/v1/auth/oauth/github/authorize'
    $hUrl = $hAuth.Body.data.authorizeUrl
    Check '发起 GitHub 登录返回授权地址' ($hAuth.Status -eq 200 -and $hUrl -like "*127.0.0.1:$MockPort/github/authorize*") ("status={0} url={1}" -f $hAuth.Status, $hUrl)
    $hAuthorize = Send-Json -Method 'GET' -Path $hUrl
    $hCallback = Send-Json -Method 'GET' -Path $hAuthorize.Location
    Check 'GitHub 回调跳回前端换取页' ($hCallback.Status -eq 302 -and $hCallback.Location -like '*/auth/oauth/callback?code=*&provider=github*') ("status={0} location={1}" -f $hCallback.Status, $hCallback.Location)
    $hCode = Get-QueryValue -Url $hCallback.Location -Key 'code'
    $hExchange = Send-Json -Method 'POST' -Path '/api/v1/auth/oauth/exchange' -Body @{ code = $hCode }
    Check 'GitHub 登录换取令牌并带出邮箱' ($hExchange.Status -eq 200 -and $hExchange.Body.data.accessToken -and $hExchange.Body.data.user.email -eq 'github.user@example.com') ("status={0} email={1}" -f $hExchange.Status, $hExchange.Body.data.user.email)

    # 8) 已绑定其他账号的第三方身份禁止重复绑定
    $conflict = Send-Json -Method 'POST' -Path '/api/v1/auth/oauth/google/bind' -Token $demoToken
    $conflictAuthorize = Send-Json -Method 'GET' -Path $conflict.Body.data.authorizeUrl
    $conflictCallback = Send-Json -Method 'GET' -Path $conflictAuthorize.Location
    Check '已绑定其他账号的 Google 身份禁止重复绑定' ($conflictCallback.Status -eq 302 -and $conflictCallback.Location -like '*/settings/security?oauth=error*') ("status={0} location={1}" -f $conflictCallback.Status, $conflictCallback.Location)

    # 9) Zotero 文献库连接（只读权限，tokenSecret 作为 API Key 调 /keys/current）
    $beforeConns = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections' -Token $demoToken
    $beforeIds = @($beforeConns.Body.data.connections | ForEach-Object { $_.id })
    $connAuth = Send-Json -Method 'POST' -Path '/api/v1/zotero/connections/authorize' -Token $demoToken -Body '{}'
    $connUrl = $connAuth.Body.data.authorizeUrl
    Check 'Zotero 连接授权请求只读文献库权限' ($connAuth.Status -eq 200 -and $connUrl -like '*library_access=1*' -and $connUrl -like '*write_access=0*' -and $connUrl -notlike '*identity=1*') ("status={0} url={1}" -f $connAuth.Status, $connUrl)
    $connAuthorize = Send-Json -Method 'GET' -Path $connUrl
    $connCallback = Send-Json -Method 'GET' -Path $connAuthorize.Location
    Check 'Zotero 连接回调跳回安全设置' ($connCallback.Status -eq 302 -and $connCallback.Location -like '*/settings/security?zotero=connected*') ("status={0} location={1}" -f $connCallback.Status, $connCallback.Location)
    $afterConns = Send-Json -Method 'GET' -Path '/api/v1/zotero/connections' -Token $demoToken
    $activeCount = @($afterConns.Body.data.connections | Where-Object { $_.status -eq 'ACTIVE' }).Count
    Check '连接列表出现 ACTIVE 连接' ($afterConns.Status -eq 200 -and $activeCount -ge 1) ("status={0} active={1}" -f $afterConns.Status, $activeCount)
    $newConnId = $null
    foreach ($conn in @($afterConns.Body.data.connections)) {
        if ($beforeIds -notcontains $conn.id) {
            $newConnId = $conn.id
        }
    }
    if ($newConnId) {
        $library = Send-Json -Method 'GET' -Path "/api/v1/zotero/library?integrationId=$newConnId" -Token $demoToken
        $libCount = @($library.Body.data.libraries).Count
        Check 'OAuth1 连接凭证可读取 Zotero 文献库' ($library.Status -eq 200 -and $libCount -ge 1) ("status={0} libraries={1}" -f $library.Status, $libCount)
    } else {
        Check 'OAuth1 连接凭证可读取 Zotero 文献库' $false '未找到新建连接 ID'
    }
    foreach ($conn in @($afterConns.Body.data.connections)) {
        if ($beforeIds -notcontains $conn.id) {
            Send-Json -Method 'DELETE' -Path "/api/v1/zotero/connections/$($conn.id)" -Token $demoToken | Out-Null
        }
    }

    # 10) 无效 state 回调跳回登录页并携带错误信息
    $invalid = Send-Json -Method 'GET' -Path '/api/v1/auth/oauth/google/callback?code=x&state=invalid'
    Check '无效 state 回调跳回登录页错误' ($invalid.Status -eq 302 -and $invalid.Location -like '*/auth/login?oauth=error*') ("status={0} location={1}" -f $invalid.Status, $invalid.Location)
} finally {
    if ($startedBackendPid) {
        Stop-ProcessQuiet -ProcessId $startedBackendPid
        if (-not (Wait-PortClosed -Port $BackendPort -TimeoutSec 10)) {
            Stop-PortListener -Port $BackendPort
            [void](Wait-PortClosed -Port $BackendPort -TimeoutSec 10)
        }
        Write-Host ("已停止本次启动的 Mock 配置后端（PID {0}）" -f $startedBackendPid)
    }
    if ($startedMockPid) {
        Stop-ProcessQuiet -ProcessId $startedMockPid
        [void](Wait-PortClosed -Port $MockPort -TimeoutSec 5)
        Write-Host ("已停止本次启动的 OAuth Mock（PID {0}）" -f $startedMockPid)
    }
    Clear-MockEnv
    if (-not $NoRestore -and $startedBackendPid) {
        try {
            Start-Sleep -Seconds 1
            if (-not (Test-PortListen -Port $BackendPort)) {
                $normalPid = Start-BackendService
                Write-Host ("已恢复常规配置后端（PID {0}）" -f $normalPid)
            } else {
                Write-Host '端口仍被占用，未恢复常规配置后端，请手动检查'
            }
        } catch {
            Write-Warning ("恢复常规配置后端失败：{0}" -f $_.Exception.Message)
        }
    }
}

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
