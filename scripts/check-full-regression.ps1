# 全开发版本全流程回归：新增功能 + 非常规操作 + 异常处理
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-full-regression.ps1
# 退出码：0=全部通过，1=有失败项，2=服务未就绪

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$AdminEmail = 'admin@research.local',
    [string]$AdminPassword = 'Admin@123456'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(120)
$failures = 0
$observations = New-Object System.Collections.ArrayList
$root = Split-Path -Parent $PSScriptRoot
$fixtureDir = Join-Path $root 'database/test-fixtures'

function Send-Json {
    param([string]$Method, [string]$Path, $Body, [string]$Token)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 8 -Compress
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
    $content = [System.Net.Http.MultipartFormDataContent]::new()
    $bytes = [System.IO.File]::ReadAllBytes($FilePath)
    $fileContent = [System.Net.Http.ByteArrayContent]::new($bytes)
    $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/pdf')
    $content.Add($fileContent, 'file', [System.IO.Path]::GetFileName($FilePath))
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Post, "$BaseUrl$Path")
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    $request.Content = $content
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

function Observe {
    param([string]$Name, [string]$Detail)
    Write-Host ("  INFO  {0}  {1}" -f $Name, $Detail) -ForegroundColor Yellow
    $null = $script:observations.Add("$Name：$Detail")
}

function Wait-FileStatus {
    param([long]$FileId, [string]$Token, [int]$TimeoutSec = 90)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/files/$FileId" -Token $Token
        if ($r.Status -eq 200 -and ($r.Body.data.processStatus -eq 'COMPLETED' -or $r.Body.data.processStatus -eq 'FAILED')) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 800
    }
    return $null
}

Write-Host '==== 全开发版本全流程回归 ====' -ForegroundColor Cyan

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

# ---------------------------------------------------------------------------
# 1) 认证异常场景
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 认证异常 --' -ForegroundColor Cyan
$suffix = Get-Random -Minimum 100000 -Maximum 999999
$userAEmail = "full-a-$suffix@research.local"
$userBEmail = "full-b-$suffix@research.local"
$initialPassword = 'Full@123456'
$resetPassword = 'Full@654321'

$regA = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = $userAEmail; password = $initialPassword; displayName = '全流程A' }
$aToken = $regA.Body.data.accessToken
$userAId = $regA.Body.data.user.id
Check '注册用户 A 成功' ($regA.Status -eq 200 -and $aToken) ("status={0} id={1}" -f $regA.Status, $userAId)

$regB = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = $userBEmail; password = $initialPassword; displayName = '全流程B' }
$bToken = $regB.Body.data.accessToken
$userBId = $regB.Body.data.user.id
Check '注册用户 B 成功' ($regB.Status -eq 200 -and $bToken) ("status={0} id={1}" -f $regB.Status, $userBId)

$dup = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = $userAEmail; password = $initialPassword; displayName = '重复注册' }
Check '重复邮箱注册被拒' ($dup.Status -eq 409 -or $dup.Body.code -eq 40900) ("status={0} code={1}" -f $dup.Status, $dup.Body.code)

$badJson = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'not-an-email'; password = '' }
Check '非法登录参数返回 40001' ($badJson.Status -eq 400 -and $badJson.Body.code -eq 40001) ("status={0} code={1}" -f $badJson.Status, $badJson.Body.code)

$noUser = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = "ghost-$suffix@research.local"; password = 'Ghost@123456' }
Check '不存在账号登录返回 40101' ($noUser.Status -eq 401 -and $noUser.Body.code -eq 40101) ("status={0} code={1}" -f $noUser.Status, $noUser.Body.code)

$fakeToken = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token 'invalid.token.value'
Check '伪造令牌返回 401' ($fakeToken.Status -eq 401) ("status={0}" -f $fakeToken.Status)

$emptyName = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "nm-$suffix@research.local"; password = 'Full@123456'; displayName = '' }
Check '空显示名称注册返回 40001' ($emptyName.Status -eq 400 -and $emptyName.Body.code -eq 40001) ("status={0} code={1}" -f $emptyName.Status, $emptyName.Body.code)

$longName = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = "ln-$suffix@research.local"; password = 'Full@123456'; displayName = ('名' * 65) }
Check '超长显示名称注册返回 40001' ($longName.Status -eq 400 -and $longName.Body.code -eq 40001) ("status={0} code={1}" -f $longName.Status, $longName.Body.code)

# ---------------------------------------------------------------------------
# 2) 邮箱找回密码（含限流与错误次数）
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 邮箱找回密码 --' -ForegroundColor Cyan
$ghostForgot = Send-Json -Method 'POST' -Path '/api/v1/auth/password/forgot' -Body @{ email = "ghost-$suffix@research.local" }
Check '未注册邮箱不泄露账号存在性' ($ghostForgot.Status -eq 200 -and $null -eq $ghostForgot.Body.data.debugCode) ("status={0} debugCode={1}" -f $ghostForgot.Status, $ghostForgot.Body.data.debugCode)

$forgot = Send-Json -Method 'POST' -Path '/api/v1/auth/password/forgot' -Body @{ email = $userAEmail }
$code = $forgot.Body.data.debugCode
Check '已注册邮箱下发验证码' ($forgot.Status -eq 200 -and $code -and $code.Length -eq 6) ("status={0} hasCode={1}" -f $forgot.Status, [bool]$code)

$wrongCode = '000000'
if ($code -eq '000000') { $wrongCode = '111111' }
$badReset = Send-Json -Method 'POST' -Path '/api/v1/auth/password/reset' -Body @{ email = $userAEmail; code = $wrongCode; newPassword = $resetPassword }
Check '错误验证码重置被拒' ($badReset.Status -eq 400 -and $badReset.Body.code -eq 40000) ("status={0} code={1}" -f $badReset.Status, $badReset.Body.code)

$weakReset = Send-Json -Method 'POST' -Path '/api/v1/auth/password/reset' -Body @{ email = $userAEmail; code = $code; newPassword = '123' }
Check '弱密码重置被拒 40001' ($weakReset.Status -eq 400 -and $weakReset.Body.code -eq 40001) ("status={0} code={1}" -f $weakReset.Status, $weakReset.Body.code)

$shortCode = Send-Json -Method 'POST' -Path '/api/v1/auth/password/reset' -Body @{ email = $userAEmail; code = '123'; newPassword = $resetPassword }
Check '验证码位数不合法被拒 40001' ($shortCode.Status -eq 400 -and $shortCode.Body.code -eq 40001) ("status={0} code={1}" -f $shortCode.Status, $shortCode.Body.code)

$repeatForgot = Send-Json -Method 'POST' -Path '/api/v1/auth/password/forgot' -Body @{ email = $userAEmail }
Check '60 秒内重复申请被限流不下发新码' ($repeatForgot.Status -eq 200 -and $null -eq $repeatForgot.Body.data.debugCode) ("status={0} debugCode={1}" -f $repeatForgot.Status, $repeatForgot.Body.data.debugCode)

# JWT 的 iat 精度为秒，等待跨过整秒可确保旧令牌的签发秒严格早于吊销时间
Start-Sleep -Milliseconds (1050 - [DateTime]::Now.Millisecond)
$reset = Send-Json -Method 'POST' -Path '/api/v1/auth/password/reset' -Body @{ email = $userAEmail; code = $code; newPassword = $resetPassword }
Check '正确验证码重置成功' ($reset.Status -eq 200) ("status={0}" -f $reset.Status)

$revoked = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token $aToken
Check '重置密码后旧令牌立即失效' ($revoked.Status -eq 401) ("status={0} code={1}" -f $revoked.Status, $revoked.Body.code)

$relogin = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $userAEmail; password = $resetPassword }
$aToken = $relogin.Body.data.accessToken
Check '新密码可登录' ($relogin.Status -eq 200 -and $aToken) ("status={0}" -f $relogin.Status)

$reuseCode = Send-Json -Method 'POST' -Path '/api/v1/auth/password/reset' -Body @{ email = $userAEmail; code = $code; newPassword = 'Full@777777' }
Check '已使用验证码不可复用' ($reuseCode.Status -eq 400) ("status={0} code={1}" -f $reuseCode.Status, $reuseCode.Body.code)

# ---------------------------------------------------------------------------
# 3) 项目与越权
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 项目与越权 --' -ForegroundColor Cyan
$project = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $aToken -Body @{ name = "全流程项目 $suffix"; description = '全流程回归测试' }
$aProjectId = $project.Body.data.id
Check '创建项目成功' ($project.Status -eq 200 -and $aProjectId) ("status={0} id={1}" -f $project.Status, $aProjectId)

$emptyProject = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $aToken -Body @{ name = '' }
Check '空项目名被拒 40001' ($emptyProject.Status -eq 400 -and $emptyProject.Body.code -eq 40001) ("status={0} code={1}" -f $emptyProject.Status, $emptyProject.Body.code)

$longProject = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $aToken -Body @{ name = ('项' * 129) }
Check '超长项目名被拒 40001' ($longProject.Status -eq 400 -and $longProject.Body.code -eq 40001) ("status={0} code={1}" -f $longProject.Status, $longProject.Body.code)

$xss = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $aToken -Body @{ name = '<script>alert(1)</script>'; description = "<img src=x onerror=alert(1)>" }
Check '含脚本字符的项目名可正常存储' ($xss.Status -eq 200) ("status={0} name={1}" -f $xss.Status, $xss.Body.data.name)
if ($xss.Status -eq 200) {
    $xssId = $xss.Body.data.id
    $null = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$xssId" -Token $aToken
}

$notFound = Send-Json -Method 'GET' -Path '/api/v1/projects/999999999' -Token $aToken
Check '不存在项目返回 404' ($notFound.Status -eq 404) ("status={0} code={1}" -f $notFound.Status, $notFound.Body.code)

$crossProject = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId" -Token $bToken
Check '他人访问项目被拒 403' ($crossProject.Status -eq 403) ("status={0} code={1}" -f $crossProject.Status, $crossProject.Body.code)

$injectKeyword = [System.Uri]::EscapeDataString("' OR 1=1 --")
$searchInject = Send-Json -Method 'GET' -Path "/api/v1/projects?keyword=$injectKeyword&pageNum=1&pageSize=20" -Token $bToken
Check '注入型关键字不放大查询范围' ($searchInject.Status -eq 200 -and @($searchInject.Body.data.records).Count -eq 0) ("status={0} records={1}" -f $searchInject.Status, @($searchInject.Body.data.records).Count)

# ---------------------------------------------------------------------------
# 4) 文件上传：非法类型、损坏文件、重试、批次、越权
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 文件上传与异常 --' -ForegroundColor Cyan
$txtPath = Join-Path $fixtureDir 'note.txt'
$badType = Send-Upload -Path "/api/v1/projects/$aProjectId/files" -FilePath $txtPath -Token $aToken
Check '非 PDF 文件被拒' ($badType.Status -eq 400) ("status={0} code={1}" -f $badType.Status, $badType.Body.code)

$corruptPath = Join-Path $fixtureDir 'corrupt.pdf'
$corrupt = Send-Upload -Path "/api/v1/projects/$aProjectId/files" -FilePath $corruptPath -Token $aToken
Check '损坏 PDF 上传受理' ($corrupt.Status -eq 200 -and $corrupt.Body.data.fileId) ("status={0} fileId={1}" -f $corrupt.Status, $corrupt.Body.data.fileId)
$corruptId = $corrupt.Body.data.fileId
$corruptFinal = Wait-FileStatus -FileId $corruptId -Token $aToken
Check '损坏 PDF 解析失败且有原因' ($null -ne $corruptFinal -and $corruptFinal.processStatus -eq 'FAILED' -and $corruptFinal.errorMessage) ("status={0} error={1}" -f $corruptFinal.processStatus, $corruptFinal.errorMessage)

$retry = Send-Json -Method 'POST' -Path "/api/v1/files/$corruptId/retry" -Token $aToken
Check '失败文件可重试' ($retry.Status -eq 200) ("status={0}" -f $retry.Status)
$retried = Wait-FileStatus -FileId $corruptId -Token $aToken
Check '重试后失败可复现' ($null -ne $retried -and $retried.processStatus -eq 'FAILED') ("status={0}" -f $retried.processStatus)

$crossUpload = Send-Upload -Path "/api/v1/projects/$aProjectId/files" -FilePath $txtPath -Token $bToken
Check '向他人项目上传被拒 403' ($crossUpload.Status -eq 403) ("status={0} code={1}" -f $crossUpload.Status, $crossUpload.Body.code)

$emptyFile = [System.IO.Path]::GetTempFileName()
Set-Content -Path $emptyFile -Value '' -NoNewline
$emptyUpload = Send-Upload -Path "/api/v1/projects/$aProjectId/files" -FilePath $emptyFile -Token $aToken
Check '空文件上传被明确拒绝' ($emptyUpload.Status -ge 400 -and $emptyUpload.Status -lt 500 -and $emptyUpload.Body.code -ne 40100) ("status={0} code={1}" -f $emptyUpload.Status, $emptyUpload.Body.code)
Remove-Item $emptyFile -Force -ErrorAction SilentlyContinue

$samplePath = Join-Path $fixtureDir 'sample.pdf'
$batchResults = @()
foreach ($i in 1..2) {
    $batchResults += Send-Upload -Path "/api/v1/projects/$aProjectId/files" -FilePath $samplePath -Token $aToken
}
$dupUpload = $batchResults[1]
Check '批量上传首个文件成功' ($batchResults[0].Status -eq 200 -and -not $batchResults[0].Body.data.duplicated) ("status={0} fileId={1}" -f $batchResults[0].Status, $batchResults[0].Body.data.fileId)
Check '重复文件命中复用' ($dupUpload.Status -eq 200 -and $dupUpload.Body.data.duplicated -eq $true) ("duplicated={0}" -f $dupUpload.Body.data.duplicated)
$sampleFileId = $batchResults[0].Body.data.fileId
$sampleFinal = Wait-FileStatus -FileId $sampleFileId -Token $aToken
Check '样本 PDF 解析完成' ($null -ne $sampleFinal -and $sampleFinal.processStatus -eq 'COMPLETED' -and $sampleFinal.pageCount -ge 1) ("status={0} pages={1}" -f $sampleFinal.processStatus, $sampleFinal.pageCount)

# ---------------------------------------------------------------------------
# 5) 知识 + 图谱版本（含异常路径）
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 知识与图谱版本 --' -ForegroundColor Cyan
$k1 = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge" -Token $aToken -Body @{ title = '全流程节点一'; content = '全流程测试节点一的内容'; knowledgeType = 'CONCEPT' }
$k1Id = $k1.Body.data.id
Check '创建知识成功' ($k1.Status -eq 200 -and $k1Id) ("status={0} id={1}" -f $k1.Status, $k1Id)

$emptyTitle = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge" -Token $aToken -Body @{ title = ''; content = '内容' }
Check '空标题知识被拒 40001' ($emptyTitle.Status -eq 400 -and $emptyTitle.Body.code -eq 40001) ("status={0} code={1}" -f $emptyTitle.Status, $emptyTitle.Body.code)

$longContent = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge" -Token $aToken -Body @{ title = '超长内容'; content = ('字' * 20001) }
Check '超长内容知识被拒 40001' ($longContent.Status -eq 400 -and $longContent.Body.code -eq 40001) ("status={0} code={1}" -f $longContent.Status, $longContent.Body.code)

$null = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$k1Id/approve" -Token $aToken
$k2 = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge" -Token $aToken -Body @{ title = '全流程节点二'; content = '全流程测试节点二的内容'; knowledgeType = 'CONCEPT' }
$k2Id = $k2.Body.data.id
$null = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$k2Id/approve" -Token $aToken
$graph = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId/knowledge/graph" -Token $aToken
Check '审核后知识进入图谱' ($graph.Status -eq 200 -and @($graph.Body.data.nodes).Count -eq 2) ("nodes={0}" -f @($graph.Body.data.nodes).Count)

$selfRel = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge/relations" -Token $aToken -Body @{ sourceKnowledgeId = $k1Id; targetKnowledgeId = $k1Id; relationType = 'RELATED_TO' }
Check '自关联关系被拒 42200' ($selfRel.Status -eq 422 -and $selfRel.Body.code -eq 42200) ("status={0} code={1}" -f $selfRel.Status, $selfRel.Body.code)

$relation = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge/relations" -Token $aToken -Body @{ sourceKnowledgeId = $k1Id; targetKnowledgeId = $k2Id; relationType = 'RELATED_TO'; label = '全流程关系' }
Check '创建关系成功' ($relation.Status -eq 200) ("status={0}" -f $relation.Status)

$v1 = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge/graph/versions" -Token $aToken -Body @{ changeNote = '全流程版本一' }
$v1Id = $v1.Body.data.id
Check '创建图谱版本成功' ($v1.Status -eq 200 -and $v1Id -and $v1.Body.data.nodeCount -ge 2) ("status={0} nodes={1}" -f $v1.Status, $v1.Body.data.nodeCount)

$selfCompare = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId/knowledge/graph/versions/compare?fromId=$v1Id&toId=$v1Id" -Token $aToken
Check '版本自身对比无差异' ($selfCompare.Status -eq 200 -and @($selfCompare.Body.data.addedNodes).Count -eq 0) ("status={0} added={1}" -f $selfCompare.Status, @($selfCompare.Body.data.addedNodes).Count)

$badRestore = Send-Json -Method 'POST' -Path "/api/v1/projects/$aProjectId/knowledge/graph/versions/999999999/restore" -Token $aToken
Check '恢复不存在版本返回 404' ($badRestore.Status -eq 404) ("status={0} code={1}" -f $badRestore.Status, $badRestore.Body.code)

$crossVersions = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId/knowledge/graph/versions" -Token $bToken
Check '他人读取版本列表被拒 403' ($crossVersions.Status -eq 403) ("status={0} code={1}" -f $crossVersions.Status, $crossVersions.Body.code)

# ---------------------------------------------------------------------------
# 6) 举报与资源审核
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 举报与审核 --' -ForegroundColor Cyan
$ghostReport = Send-Json -Method 'POST' -Path '/api/v1/reports' -Token $bToken -Body @{ resourceType = 'KNOWLEDGE'; resourceId = 999999999; reason = '内容不实' }
Check '举报不存在资源返回 404' ($ghostReport.Status -eq 404) ("status={0} code={1}" -f $ghostReport.Status, $ghostReport.Body.code)

$selfReport = Send-Json -Method 'POST' -Path '/api/v1/reports' -Token $aToken -Body @{ resourceType = 'KNOWLEDGE'; resourceId = $k1Id; reason = '内容不实' }
Check '不能举报自己创建的资源' ($selfReport.Status -eq 422 -and $selfReport.Body.code -eq 42200) ("status={0} code={1}" -f $selfReport.Status, $selfReport.Body.code)

$badTypeReport = Send-Json -Method 'POST' -Path '/api/v1/reports' -Token $bToken -Body @{ resourceType = 'UNKNOWN'; resourceId = $k1Id; reason = '内容不实' }
Check '非法举报资源类型被拒' ($badTypeReport.Status -eq 400) ("status={0} code={1}" -f $badTypeReport.Status, $badTypeReport.Body.code)

$report = Send-Json -Method 'POST' -Path '/api/v1/reports' -Token $bToken -Body @{ resourceType = 'KNOWLEDGE'; resourceId = $k1Id; reason = '内容不实'; description = '全流程回归测试举报' }
$reportId = $report.Body.data.id
Check '提交举报成功' ($report.Status -eq 200 -and $reportId) ("status={0} status={1}" -f $report.Status, $report.Body.data.status)

$dupReport = Send-Json -Method 'POST' -Path '/api/v1/reports' -Token $bToken -Body @{ resourceType = 'KNOWLEDGE'; resourceId = $k1Id; reason = '内容不实' }
Check '重复待处理举报返回 409' ($dupReport.Status -eq 409) ("status={0} code={1}" -f $dupReport.Status, $dupReport.Body.code)

$nonAdminReports = Send-Json -Method 'GET' -Path '/api/v1/admin/reports?status=PENDING' -Token $bToken
Check '普通用户访问举报管理被拒 403' ($nonAdminReports.Status -eq 403) ("status={0} code={1}" -f $nonAdminReports.Status, $nonAdminReports.Body.code)

$adminLogin = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $AdminEmail; password = $AdminPassword }
$adminToken = $adminLogin.Body.data.accessToken
$adminMe = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token $adminToken
$adminId = $adminMe.Body.data.id
Check '管理员登录成功' ($adminLogin.Status -eq 200 -and $adminToken) ("status={0}" -f $adminLogin.Status)

$adminList = Send-Json -Method 'GET' -Path '/api/v1/admin/reports?status=PENDING&pageNum=1&pageSize=20' -Token $adminToken
$hit = @($adminList.Body.data.records | Where-Object { $_.id -eq $reportId })
Check '管理员列表可见举报' ($adminList.Status -eq 200 -and $hit.Count -eq 1) ("total={0} hit={1}" -f $adminList.Body.data.total, $hit.Count)

$badAction = Send-Json -Method 'POST' -Path "/api/v1/admin/reports/$reportId/handle" -Token $adminToken -Body @{ action = 'UNKNOWN'; note = '非法动作' }
Check '非法处理动作被拒' ($badAction.Status -eq 400) ("status={0} code={1}" -f $badAction.Status, $badAction.Body.code)

$handle = Send-Json -Method 'POST' -Path "/api/v1/admin/reports/$reportId/handle" -Token $adminToken -Body @{ action = 'TAKE_DOWN'; note = '全流程回归：内容不实，下架' }
Check '下架处理成功' ($handle.Status -eq 200 -and $handle.Body.data.status -eq 'RESOLVED') ("status={0}" -f $handle.Body.data.status)

$graphAfter = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId/knowledge/graph" -Token $aToken
Check '下架后知识从图谱移除' ($graphAfter.Status -eq 200 -and @($graphAfter.Body.data.nodes).Count -eq 1) ("status={0} nodes={1}" -f $graphAfter.Status, @($graphAfter.Body.data.nodes).Count)

$ghostHandle = Send-Json -Method 'POST' -Path '/api/v1/admin/reports/999999999/handle' -Token $adminToken -Body @{ action = 'DISMISS'; note = '不存在' }
Check '处理不存在举报返回 404' ($ghostHandle.Status -eq 404) ("status={0} code={1}" -f $ghostHandle.Status, $ghostHandle.Body.code)

$notifications = Send-Json -Method 'GET' -Path '/api/v1/notifications?pageNum=1&pageSize=20' -Token $bToken
$notified = @($notifications.Body.data.records | Where-Object { $_.businessType -eq 'REPORT' })
Check '举报人收到处理通知' ($notifications.Status -eq 200 -and $notified.Count -ge 1) ("count={0}" -f $notified.Count)

# ---------------------------------------------------------------------------
# 7) 定向分享：EDIT / VIEW / 撤销
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 定向分享 --' -ForegroundColor Cyan
$shareEdit = Send-Json -Method 'POST' -Path '/api/v1/shares' -Token $aToken -Body @{ resourceType = 'KNOWLEDGE_GRAPH'; resourceId = $aProjectId; targetUserId = $adminId; permission = 'EDIT'; note = '全流程 EDIT' }
$shareEditId = $shareEdit.Body.data.id
Check '创建 EDIT 分享成功' ($shareEdit.Status -eq 200 -and $shareEditId) ("status={0} id={1}" -f $shareEdit.Status, $shareEditId)

$editGraph = Send-Json -Method 'GET' -Path "/api/v1/shares/$shareEditId/graph" -Token $adminToken
Check '接收方打开共享图谱可编辑' ($editGraph.Status -eq 200 -and $editGraph.Body.data.editable -eq $true) ("editable={0} nodes={1}" -f $editGraph.Body.data.editable, @($editGraph.Body.data.nodes).Count)

$sharedNode = Send-Json -Method 'POST' -Path "/api/v1/shares/$shareEditId/graph/nodes" -Token $adminToken -Body @{ title = '共享编辑节点'; content = '由接收方在共享图谱中创建'; knowledgeType = 'CONCEPT' }
Check 'EDIT 权限可新增节点' ($sharedNode.Status -eq 200) ("status={0}" -f $sharedNode.Status)

$shareView = Send-Json -Method 'POST' -Path '/api/v1/shares' -Token $aToken -Body @{ resourceType = 'KNOWLEDGE_GRAPH'; resourceId = $aProjectId; targetUserId = $adminId; permission = 'VIEW'; note = '全流程 VIEW' }
$shareViewId = $shareView.Body.data.id
Check '创建 VIEW 分享成功' ($shareView.Status -eq 200 -and $shareViewId) ("status={0}" -f $shareView.Status)

$viewGraph = Send-Json -Method 'GET' -Path "/api/v1/shares/$shareViewId/graph" -Token $adminToken
Check 'VIEW 分享只读可打开' ($viewGraph.Status -eq 200 -and $viewGraph.Body.data.editable -eq $false) ("editable={0}" -f $viewGraph.Body.data.editable)

$viewWrite = Send-Json -Method 'POST' -Path "/api/v1/shares/$shareViewId/graph/nodes" -Token $adminToken -Body @{ title = '越权节点'; content = '只读分享不应允许写入'; knowledgeType = 'CONCEPT' }
Check 'VIEW 权限写入被拒 403' ($viewWrite.Status -eq 403) ("status={0} code={1}" -f $viewWrite.Status, $viewWrite.Body.code)

$expired = Send-Json -Method 'POST' -Path '/api/v1/shares' -Token $aToken -Body @{ resourceType = 'KNOWLEDGE_GRAPH'; resourceId = $aProjectId; targetUserId = $adminId; permission = 'VIEW'; expiresAt = '2020-01-01T00:00:00' }
Check '过期有效期分享被拒 400' ($expired.Status -eq 400) ("status={0} code={1}" -f $expired.Status, $expired.Body.code)

$ghostShare = Send-Json -Method 'POST' -Path '/api/v1/shares' -Token $aToken -Body @{ resourceType = 'KNOWLEDGE_GRAPH'; resourceId = $aProjectId; targetUserId = 999999999; permission = 'VIEW' }
Check '分享给不存在用户被拒 404' ($ghostShare.Status -eq 404) ("status={0} code={1}" -f $ghostShare.Status, $ghostShare.Body.code)

$badRevoke = Send-Json -Method 'DELETE' -Path "/api/v1/shares/$shareEditId" -Token $bToken
Check '非发起人撤销分享被拒 403' ($badRevoke.Status -eq 403) ("status={0} code={1}" -f $badRevoke.Status, $badRevoke.Body.code)

$revoke = Send-Json -Method 'DELETE' -Path "/api/v1/shares/$shareEditId" -Token $aToken
Check '发起人撤销分享成功' ($revoke.Status -eq 200) ("status={0}" -f $revoke.Status)
$afterRevoke = Send-Json -Method 'GET' -Path "/api/v1/shares/$shareEditId/graph" -Token $adminToken
Check '撤销后共享图谱不可访问' ($afterRevoke.Status -eq 404) ("status={0} code={1}" -f $afterRevoke.Status, $afterRevoke.Body.code)
$null = Send-Json -Method 'DELETE' -Path "/api/v1/shares/$shareViewId" -Token $aToken

# ---------------------------------------------------------------------------
# 8) 配额与支付（沙箱 + 幂等）
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 配额与支付 --' -ForegroundColor Cyan
$plans = Send-Json -Method 'GET' -Path '/api/v1/quota/plans' -Token $aToken
$planList = @($plans.Body.data)
Check '套餐列表可用' ($plans.Status -eq 200 -and $planList.Count -ge 1) ("status={0} plans={1}" -f $plans.Status, $planList.Count)

if ($planList.Count -ge 1) {
    $planId = $planList[0].id
    $order = Send-Json -Method 'POST' -Path '/api/v1/payment/orders' -Token $aToken -Body @{ planId = $planId; paymentMethod = 'SANDBOX' }
    $orderNo = $order.Body.data.orderNo
    Check '创建沙箱订单成功' ($order.Status -eq 200 -and $orderNo) ("status={0} orderNo={1}" -f $order.Status, $orderNo)

    $paid = Send-Json -Method 'POST' -Path "/api/v1/payment/orders/$orderNo/pay" -Token $aToken
    Check '沙箱支付成功' ($paid.Status -eq 200 -and $paid.Body.data.status -eq 'PAID') ("status={0}" -f $paid.Body.data.status)

    $paidAgain = Send-Json -Method 'POST' -Path "/api/v1/payment/orders/$orderNo/pay" -Token $aToken
    Check '重复支付幂等且仍为已支付' ($paidAgain.Status -eq 200 -and $paidAgain.Body.data.status -eq 'PAID') ("status={0} paidAt={1}" -f $paidAgain.Body.data.status, $paidAgain.Body.data.paidAt)

    $cancelPaid = Send-Json -Method 'POST' -Path "/api/v1/payment/orders/$orderNo/cancel" -Token $aToken
    Check '已支付订单不可取消 409' ($cancelPaid.Status -eq 409) ("status={0} code={1}" -f $cancelPaid.Status, $cancelPaid.Body.code)

    $ghostOrder = Send-Json -Method 'GET' -Path '/api/v1/payment/orders/NOT-EXIST-ORDER' -Token $aToken
    Check '不存在订单返回 404' ($ghostOrder.Status -eq 404) ("status={0} code={1}" -f $ghostOrder.Status, $ghostOrder.Body.code)

    $badPlan = Send-Json -Method 'POST' -Path '/api/v1/payment/orders' -Token $aToken -Body @{ planId = 999999999; paymentMethod = 'SANDBOX' }
    Check '不存在套餐下单被拒 404' ($badPlan.Status -eq 404) ("status={0} code={1}" -f $badPlan.Status, $badPlan.Body.code)

    $alipayOrder = Send-Json -Method 'POST' -Path '/api/v1/payment/orders' -Token $aToken -Body @{ planId = $planId; paymentMethod = 'ALIPAY' }
    if ($alipayOrder.Status -eq 200) {
        Observe '支付宝网关已配置' ("订单 {0} 创建成功，cashierUrl={1}" -f $alipayOrder.Body.data.orderNo, $alipayOrder.Body.data.cashierUrl)
    } else {
        Check '未配置支付宝时明确报错' ($alipayOrder.Status -eq 422 -and $alipayOrder.Body.code -eq 42200) ("status={0} code={1}" -f $alipayOrder.Status, $alipayOrder.Body.code)
    }
}

# ---------------------------------------------------------------------------
# 9) 禁用用户即时吊销
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 禁用用户即时吊销 --' -ForegroundColor Cyan
$disable = Send-Json -Method 'PUT' -Path "/api/v1/admin/users/$userBId/status" -Token $adminToken -Body @{ status = 'DISABLED' }
Check '管理员禁用用户成功' ($disable.Status -eq 200) ("status={0}" -f $disable.Status)

$bAfterDisable = Send-Json -Method 'GET' -Path '/api/v1/users/me' -Token $bToken
Check '禁用后旧令牌立即失效' ($bAfterDisable.Status -eq 401) ("status={0} code={1}" -f $bAfterDisable.Status, $bAfterDisable.Body.code)

$bLoginDisabled = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $userBEmail; password = $initialPassword }
Check '禁用账号无法登录' ($bLoginDisabled.Status -eq 403 -or $bLoginDisabled.Body.code -eq 40301) ("status={0} code={1}" -f $bLoginDisabled.Status, $bLoginDisabled.Body.code)

$selfDisable = Send-Json -Method 'PUT' -Path "/api/v1/admin/users/$adminId/status" -Token $adminToken -Body @{ status = 'DISABLED' }
Check '管理员不能禁用自己' ($selfDisable.Status -eq 422) ("status={0} code={1}" -f $selfDisable.Status, $selfDisable.Body.code)

$enable = Send-Json -Method 'PUT' -Path "/api/v1/admin/users/$userBId/status" -Token $adminToken -Body @{ status = 'ACTIVE' }
Check '管理员启用用户成功' ($enable.Status -eq 200) ("status={0}" -f $enable.Status)
$bRelogin = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $userBEmail; password = $initialPassword }
$bToken = $bRelogin.Body.data.accessToken
Check '启用后可重新登录' ($bRelogin.Status -eq 200 -and $bToken) ("status={0}" -f $bRelogin.Status)

# ---------------------------------------------------------------------------
# 10) 审计与通知权限
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 审计与通知 --' -ForegroundColor Cyan
$nonAdminAudit = Send-Json -Method 'GET' -Path '/api/v1/admin/audit-logs?pageNum=1&pageSize=5' -Token $bToken
Check '普通用户访问审计被拒 403' ($nonAdminAudit.Status -eq 403) ("status={0} code={1}" -f $nonAdminAudit.Status, $nonAdminAudit.Body.code)
$adminAudit = Send-Json -Method 'GET' -Path '/api/v1/admin/audit-logs?pageNum=1&pageSize=5' -Token $adminToken
Check '管理员可查询审计' ($adminAudit.Status -eq 200) ("status={0}" -f $adminAudit.Status)
$archivedAudit = Send-Json -Method 'GET' -Path '/api/v1/admin/audit-logs?archived=true&pageNum=1&pageSize=5' -Token $adminToken
Check '审计归档表可查询' ($archivedAudit.Status -eq 200 -and $null -ne $archivedAudit.Body.data.total) ("status={0} total={1}" -f $archivedAudit.Status, $archivedAudit.Body.data.total)
$unauthNotify = Send-Json -Method 'GET' -Path '/api/v1/notifications'
Check '未登录读取通知返回 401' ($unauthNotify.Status -eq 401) ("status={0}" -f $unauthNotify.Status)

# ---------------------------------------------------------------------------
# 11) 新增模块探活与路由冲突
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 新增模块探活 --' -ForegroundColor Cyan
Write-Host ("  INFO  探活项目 {0}，用户 A={1} B={2}" -f $aProjectId, $userAId, $userBId) -ForegroundColor Yellow
$discover = Send-Json -Method 'GET' -Path '/api/v1/groups/discover?pageNum=1&pageSize=5' -Token $bToken
Check '科研小组发现可用' ($discover.Status -eq 200) ("status={0}" -f $discover.Status)
$groupsMine = Send-Json -Method 'GET' -Path '/api/v1/groups/mine' -Token $bToken
Check '我的小组可用' ($groupsMine.Status -eq 200) ("status={0}" -f $groupsMine.Status)

foreach ($asset in @('ideas', 'datasets', 'models', 'experiments', 'achievements')) {
    # 用 ${} 界定变量名，避免 PowerShell 把 $asset?pageNum 当成同一个变量
    $assetUrl = "/api/v1/projects/$aProjectId/${asset}?pageNum=1&pageSize=5"
    $r = Send-Json -Method 'GET' -Path $assetUrl -Token $aToken
    Check ("科研资产 " + $asset + " 可用") ($r.Status -eq 200) ("status={0}" -f $r.Status)
}
$gaps = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId/research-gaps?pageNum=1&pageSize=5" -Token $aToken
Check '科研空白列表可用' ($gaps.Status -eq 200) ("status={0}" -f $gaps.Status)
$gapsCross = Send-Json -Method 'GET' -Path "/api/v1/projects/$aProjectId/research-gaps" -Token $bToken
Check '他人读取科研空白被拒 403' ($gapsCross.Status -eq 403) ("status={0} code={1}" -f $gapsCross.Status, $gapsCross.Body.code)

$myReports = Send-Json -Method 'GET' -Path '/api/v1/reports/mine?pageNum=1&pageSize=5' -Token $bToken
Check '举报专用路由未被报告详情抢占' ($myReports.Status -eq 200 -and $null -ne $myReports.Body.data.total) ("status={0} total={1}" -f $myReports.Status, $myReports.Body.data.total)
$analysisList = Send-Json -Method 'GET' -Path '/api/v1/reports?pageNum=1&pageSize=5' -Token $bToken
Check '分析报告列表可用' ($analysisList.Status -eq 200) ("status={0}" -f $analysisList.Status)
$badReportId = Send-Json -Method 'GET' -Path '/api/v1/reports/not-a-number' -Token $bToken
Check '非法报告 ID 返回 400 而非 500' ($badReportId.Status -eq 400) ("status={0} code={1}" -f $badReportId.Status, $badReportId.Body.code)

$kHistory = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$k2Id/history" -Token $aToken
Check '知识纠错历史可用' ($kHistory.Status -eq 200) ("status={0}" -f $kHistory.Status)

# ---------------------------------------------------------------------------
# 12) 清理测试数据
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '-- 清理 --' -ForegroundColor Cyan
$cleanupProject = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$aProjectId" -Token $aToken
Check '清理测试项目' ($cleanupProject.Status -eq 200) ("status={0}" -f $cleanupProject.Status)
$cleanupUsers = Send-Json -Method 'POST' -Path '/api/v1/admin/users/batch/delete' -Token $adminToken -Body @{ userIds = @($userAId, $userBId) }
Check '清理测试账号' ($cleanupUsers.Status -eq 200) ("status={0} deleted={1}" -f $cleanupUsers.Status, $cleanupUsers.Body.data.deleted)

Write-Host ''
Write-Host ("设计观察 {0} 项：" -f $observations.Count)
foreach ($o in $observations) { Write-Host ("  - " + $o) -ForegroundColor Yellow }
Write-Host ''
if ($failures -eq 0) {
    Write-Host '==== 全部通过 ====' -ForegroundColor Green
    exit 0
}
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
