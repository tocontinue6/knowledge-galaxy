# 个人记忆功能冒烟（P6/P7 Gate）：增删改查、启停、反馈历史、参数校验、用户隔离、
# 项目作用域过滤、候选提炼（对话触发）、确认/拒绝/重复处理冲突、一次性指令不落候选。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-memory.ps1
# 退出码：0=全部通过，1=有失败项，2=服务未就绪
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$AdminEmail = 'admin@research.local',
    [string]$AdminPassword = 'Admin@123456',
    [long]$ProjectId = 94,
    [long]$ConversationId = 126
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(120)
$script:failures = 0
$script:cleanupMemories = New-Object System.Collections.ArrayList

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 10 -Compress
        $request.Content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, 'application/json')
    }
    try {
        $response = $client.SendAsync($request).Result
        $text = $response.Content.ReadAsStringAsync().Result
        $parsed = $null
        if ($text) { try { $parsed = $text | ConvertFrom-Json } catch { } }
        return @{ Status = [int]$response.StatusCode; Body = $parsed; Raw = $text }
    } catch {
        return @{ Status = 0; Body = $null; Raw = $_.Exception.Message }
    }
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

Write-Host '==== 个人记忆功能冒烟 ====' -ForegroundColor Cyan

$health = Send-Json -Method 'GET' -Path '/actuator/health'
if ($health.Status -ne 200 -or -not $health.Body -or $health.Body.status -ne 'UP') {
    Write-Host '服务未就绪，请先启动后端' -ForegroundColor Red
    exit 2
}
$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $AdminEmail; password = $AdminPassword }
Check '管理员登录' ($login.Status -eq 200 -and $login.Body.code -eq 200) ("status={0}" -f $login.Status)
if ($login.Status -ne 200 -or $login.Body.code -ne 200) { exit 2 }
$token = $login.Body.data.accessToken
$stamp = Get-Date -Format 'HHmmss'
$suffix = Get-Random -Minimum 100000 -Maximum 999999

$reg = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "mem-smoke-$suffix@research.local"; password = 'Mem@123456'; displayName = '记忆冒烟隔离用户' }
Check '注册隔离用户' ($reg.Status -eq 200 -and $reg.Body.code -eq 200) ("status={0}" -f $reg.Status)
$token2 = $reg.Body.data.accessToken

try {
    # 1) 手动增改启停与反馈历史
    Write-Host ''
    Write-Host '-- 手动管理 --' -ForegroundColor Cyan
    $mCreate = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'ANSWER_PREFERENCE'; scope = 'GLOBAL'; content = "冒烟记忆-初始-$stamp" } -Token $token
    $memId = $mCreate.Body.data.id
    $null = $script:cleanupMemories.Add($memId)
    Check '新增记忆' ($mCreate.Status -eq 200 -and $mCreate.Body.code -eq 200 -and $mCreate.Body.data.status -eq 'ACTIVE' -and $mCreate.Body.data.sourceType -eq 'MANUAL') ("status={0} source={1}" -f $mCreate.Status, $mCreate.Body.data.sourceType)

    $mUpdate = Send-Json -Method 'PUT' -Path ("/api/v1/memories/{0}" -f $memId) -Body @{ content = "冒烟记忆-已编辑-$stamp"; scope = 'TASK_TYPE'; taskType = 'TRANSLATE' } -Token $token
    Check '编辑内容与作用范围' ($mUpdate.Status -eq 200 -and $mUpdate.Body.data.scope -eq 'TASK_TYPE' -and $mUpdate.Body.data.taskType -eq 'TRANSLATE' -and $mUpdate.Body.data.content -eq "冒烟记忆-已编辑-$stamp") ("scope={0} taskType={1}" -f $mUpdate.Body.data.scope, $mUpdate.Body.data.taskType)

    $mDisable = Send-Json -Method 'POST' -Path ("/api/v1/memories/{0}/disable" -f $memId) -Body $null -Token $token
    $mEnable = Send-Json -Method 'POST' -Path ("/api/v1/memories/{0}/enable" -f $memId) -Body $null -Token $token
    Check '停用与重新启用' ($mDisable.Body.data.status -eq 'DISABLED' -and $mEnable.Body.data.status -eq 'ACTIVE') ("disable={0} enable={1}" -f $mDisable.Body.data.status, $mEnable.Body.data.status)

    $mList = Send-Json -Method 'GET' -Path '/api/v1/memories?scope=TASK_TYPE&memoryType=ANSWER_PREFERENCE' -Token $token
    $listed = @($mList.Body.data | Where-Object { [long]$_.id -eq [long]$memId }).Count -gt 0
    Check '按类型与作用范围过滤' $listed ("matched={0}" -f $listed)

    $mFb = Send-Json -Method 'GET' -Path ("/api/v1/memories/{0}/feedbacks" -f $memId) -Token $token
    $actions = @($mFb.Body.data | ForEach-Object { $_.action })
    $fbOk = ($actions -contains 'CONFIRM') -and ($actions -contains 'EDIT') -and ($actions -contains 'DISABLE') -and ($actions -contains 'ENABLE')
    Check '变更历史记录完整' $fbOk ("actions={0}" -f ($actions -join ','))

    # 2) 参数校验
    Write-Host ''
    Write-Host '-- 参数校验 --' -ForegroundColor Cyan
    $badType = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'UNKNOWN'; scope = 'GLOBAL'; content = '非法类型' } -Token $token
    $longContent = '长' * 1001
    $badLong = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'ANSWER_PREFERENCE'; scope = 'GLOBAL'; content = $longContent } -Token $token
    $badScope = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'PROJECT_CONTEXT'; scope = 'PROJECT'; projectId = $null; content = '缺少项目' } -Token $token
    Check '非法类型 40000' ($badType.Body.code -eq 40000) ("code={0}" -f $badType.Body.code)
    Check '内容超长 40000' ($badLong.Body.code -eq 40000) ("code={0}" -f $badLong.Body.code)
    Check '项目范围缺少项目 40000' ($badScope.Body.code -eq 40000) ("code={0}" -f $badScope.Body.code)

    # 3) 用户隔离
    Write-Host ''
    Write-Host '-- 用户隔离 --' -ForegroundColor Cyan
    $u2List = Send-Json -Method 'GET' -Path '/api/v1/memories' -Token $token2
    $leak = @($u2List.Body.data | Where-Object { [long]$_.id -eq [long]$memId }).Count -gt 0
    Check '他人记忆列表不可见' (-not $leak) ("leaked={0}" -f $leak)
    $u2Update = Send-Json -Method 'PUT' -Path ("/api/v1/memories/{0}" -f $memId) -Body @{ content = '越权修改' } -Token $token2
    $u2Fb = Send-Json -Method 'GET' -Path ("/api/v1/memories/{0}/feedbacks" -f $memId) -Token $token2
    $u2Del = Send-Json -Method 'DELETE' -Path ("/api/v1/memories/{0}" -f $memId) -Token $token2
    Check '越权操作返回 40300' ($u2Update.Body.code -eq 40300 -and $u2Fb.Body.code -eq 40300 -and $u2Del.Body.code -eq 40300) ("update={0} feedbacks={1} delete={2}" -f $u2Update.Body.code, $u2Fb.Body.code, $u2Del.Body.code)
    $u2Missing = Send-Json -Method 'DELETE' -Path '/api/v1/memories/99999999' -Token $token2
    Check '不存在记忆返回 40400' ($u2Missing.Body.code -eq 40400) ("code={0}" -f $u2Missing.Body.code)

    # 4) 项目作用域过滤
    Write-Host ''
    Write-Host '-- 项目作用域 --' -ForegroundColor Cyan
    $mP94 = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'PROJECT_CONTEXT'; scope = 'PROJECT'; projectId = $ProjectId; content = "冒烟项目上下文-$stamp" } -Token $token
    $mP96 = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'PROJECT_CONTEXT'; scope = 'PROJECT'; projectId = 96; content = "冒烟项目96上下文-$stamp" } -Token $token
    if ($mP94.Body.code -eq 200) { $null = $script:cleanupMemories.Add($mP94.Body.data.id) }
    if ($mP96.Body.code -eq 200) { $null = $script:cleanupMemories.Add($mP96.Body.data.id) }
    $p94List = Send-Json -Method 'GET' -Path ("/api/v1/memories?projectId={0}" -f $ProjectId) -Token $token
    $p94Ids = @($p94List.Body.data | ForEach-Object { [long]$_.id })
    Check '项目记忆按项目过滤' (($p94Ids -contains [long]$mP94.Body.data.id) -and -not ($p94Ids -contains [long]$mP96.Body.data.id)) ("ids={0}" -f ($p94Ids -join ','))

    # 5) 候选提炼（对话触发）与确认/拒绝
    Write-Host ''
    Write-Host '-- 候选提炼与确认 --' -ForegroundColor Cyan
    $chat1 = Send-Json -Method 'POST' -Path ("/api/v1/conversations/{0}/messages" -f $ConversationId) -Body @{ content = "以后回答都先用要点列表呈现$stamp" } -Token $token
    Check '发送长期偏好对话' ($chat1.Status -eq 200 -and $chat1.Body.code -eq 200) ("status={0}" -f $chat1.Status)
    Start-Sleep -Seconds 1
    $cands = Send-Json -Method 'GET' -Path '/api/v1/memories/candidates' -Token $token
    $cand1 = @($cands.Body.data | Where-Object { ([string]$_.content).Contains("要点列表呈现$stamp") }) | Select-Object -First 1
    Check '规则提炼生成候选（PENDING）' ($null -ne $cand1 -and $cand1.status -eq 'PENDING' -and $cand1.sourceType -eq 'CHAT') ("candidateId={0}" -f $(if ($cand1) { $cand1.id } else { 'none' }))
    if ($cand1) {
        $accepted = Send-Json -Method 'POST' -Path ("/api/v1/memories/candidates/{0}/accept" -f $cand1.id) -Body @{ content = "回答先用要点列表呈现（已确认）$stamp" } -Token $token
        if ($accepted.Body.code -eq 200) { $null = $script:cleanupMemories.Add($accepted.Body.data.id) }
        Check '确认候选并可先修改内容' ($accepted.Status -eq 200 -and $accepted.Body.data.sourceType -eq 'CANDIDATE' -and [long]$accepted.Body.data.sourceId -eq [long]$cand1.id -and ([string]$accepted.Body.data.content).Contains('已确认')) ("code={0} source={1}" -f $accepted.Body.code, $accepted.Body.data.sourceType)
        $reAccept = Send-Json -Method 'POST' -Path ("/api/v1/memories/candidates/{0}/accept" -f $cand1.id) -Body @{} -Token $token
        Check '重复确认返回 40900' ($reAccept.Body.code -eq 40900) ("code={0}" -f $reAccept.Body.code)
    }

    $chat2 = Send-Json -Method 'POST' -Path ("/api/v1/conversations/{0}/messages" -f $ConversationId) -Body @{ content = "以后回答都分点列出$stamp" } -Token $token
    Start-Sleep -Seconds 1
    $cands2 = Send-Json -Method 'GET' -Path '/api/v1/memories/candidates' -Token $token
    $cand2 = @($cands2.Body.data | Where-Object { ([string]$_.content).Contains("分点列出$stamp") }) | Select-Object -First 1
    Check '第二个候选已生成' ($null -ne $cand2) ("candidateId={0}" -f $(if ($cand2) { $cand2.id } else { 'none' }))
    if ($cand2) {
        $rejected = Send-Json -Method 'POST' -Path ("/api/v1/memories/candidates/{0}/reject" -f $cand2.id) -Body @{ note = '冒烟拒绝' } -Token $token
        Check '拒绝候选' ($rejected.Status -eq 200 -and $rejected.Body.data.status -eq 'REJECTED') ("status={0}" -f $rejected.Body.data.status)
        $rejectAccept = Send-Json -Method 'POST' -Path ("/api/v1/memories/candidates/{0}/accept" -f $cand2.id) -Body @{} -Token $token
        Check '已拒绝候选不可再确认 40900' ($rejectAccept.Body.code -eq 40900) ("code={0}" -f $rejectAccept.Body.code)
    }

    $chat3 = Send-Json -Method 'POST' -Path ("/api/v1/conversations/{0}/messages" -f $ConversationId) -Body @{ content = "这次回答简短一点$stamp" } -Token $token
    Start-Sleep -Seconds 1
    $cands3 = Send-Json -Method 'GET' -Path '/api/v1/memories/candidates' -Token $token
    $oneTime = @($cands3.Body.data | Where-Object { ([string]$_.content).Contains("简短一点$stamp") }).Count
    Check '一次性指令不生成候选' ($oneTime -eq 0) ("matched={0}" -f $oneTime)
} finally {
    foreach ($id in $script:cleanupMemories) {
        $null = Send-Json -Method 'DELETE' -Path ("/api/v1/memories/{0}" -f $id) -Token $token
    }
}

Write-Host ''
Write-Host ("个人记忆冒烟完成：FAIL={0}" -f $script:failures) -ForegroundColor Cyan
if ($script:failures -gt 0) { exit 1 }
exit 0
