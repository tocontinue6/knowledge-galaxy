# 项目与仪表盘端到端自检（切片 2 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-project.ps1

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

Write-Host '==== 项目与仪表盘自检 ====' -ForegroundColor Cyan

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $Email; password = $Password }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败，无法继续' -ForegroundColor Red; exit 2 }
Check '演示账号登录' ($login.Status -eq 200) ("status={0}" -f $login.Status)

# 1) 仪表盘
$dash = Send-Json -Method 'GET' -Path '/api/v1/dashboard/summary' -Token $token
Check '仪表盘聚合接口' ($dash.Status -eq 200 -and $null -ne $dash.Body.data.projectCount) ("status={0} projects={1} papers={2}" -f $dash.Status, $dash.Body.data.projectCount, $dash.Body.data.paperCount)

# 2) 分页
$page = Send-Json -Method 'GET' -Path '/api/v1/projects?pageNum=1&pageSize=1' -Token $token
$pageOk = $page.Status -eq 200 -and @($page.Body.data.records).Count -le 1 -and $page.Body.data.pageSize -eq 1
Check '分页参数生效' $pageOk ("records={0} total={1} pageSize={2}" -f @($page.Body.data.records).Count, $page.Body.data.total, $page.Body.data.pageSize)

# 3) 创建
$create = Send-Json -Method 'POST' -Path '/api/v1/projects' -Token $token -Body @{ name = '自检项目'; description = '脚本创建'; researchField = '人工智能'; startDate = '2026-01-01'; endDate = '2026-12-31' }
$projectId = $create.Body.data.id
$version = $create.Body.data.version
Check '创建项目' ($create.Status -eq 200 -and $projectId -and $version -eq 0) ("id={0} version={1}" -f $projectId, $version)

# 4) 详情
$detail = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId" -Token $token
Check '项目详情' ($detail.Status -eq 200 -and $detail.Body.data.name -eq '自检项目') ("status={0}" -f $detail.Status)

# 5) 乐观锁冲突
$conflict = Send-Json -Method 'PUT' -Path "/api/v1/projects/$projectId" -Token $token -Body @{ name = '自检项目-改'; description = 'x'; researchField = '人工智能'; status = 'ACTIVE'; version = 999 }
Check '版本冲突返回 40901' ($conflict.Status -eq 409 -and $conflict.Body.code -eq 40901) ("status={0} code={1}" -f $conflict.Status, $conflict.Body.code)

# 6) 正常更新
$update = Send-Json -Method 'PUT' -Path "/api/v1/projects/$projectId" -Token $token -Body @{ name = '自检项目-已更新'; description = 'x'; researchField = '人工智能'; status = 'ACTIVE'; version = $version }
$newVersion = $update.Body.data.version
Check '正常更新并递增版本' ($update.Status -eq 200 -and $newVersion -eq ($version + 1)) ("status={0} version={1}" -f $update.Status, $newVersion)

# 7) 归档
$archive = Send-Json -Method 'PUT' -Path "/api/v1/projects/$projectId" -Token $token -Body @{ name = '自检项目-已更新'; description = 'x'; researchField = '人工智能'; status = 'ARCHIVED'; version = $newVersion }
Check '归档为 ARCHIVED' ($archive.Status -eq 200 -and $archive.Body.data.status -eq 'ARCHIVED') ("status={0}" -f $archive.Body.data.status)

# 8) 概览
$overview = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId/overview" -Token $token
Check '项目概览统计' ($overview.Status -eq 200 -and $null -ne $overview.Body.data.fileCount) ("files={0} papers={1} knowledge={2}" -f $overview.Body.data.fileCount, $overview.Body.data.paperCount, $overview.Body.data.knowledgeCount)

# 9) 越权：注册另一个账号
$suffix = Get-Random -Minimum 1000 -Maximum 9999
$otherEmail = "intruder$suffix@research.local"
$reg = Send-Json -Method 'POST' -Path '/api/v1/auth/register' -Body @{ email = $otherEmail; password = 'Intruder@123456'; displayName = '越权测试' }
$otherToken = $reg.Body.data.accessToken
$forbidden = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId" -Token $otherToken
Check '越权读取返回 40300' ($forbidden.Status -eq 403 -and $forbidden.Body.code -eq 40300) ("status={0} code={1}" -f $forbidden.Status, $forbidden.Body.code)

$forbiddenDelete = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $otherToken
Check '越权删除返回 40300' ($forbiddenDelete.Status -eq 403) ("status={0}" -f $forbiddenDelete.Status)

# 10) 列表隔离：对方看不到我的项目
$otherList = Send-Json -Method 'GET' -Path '/api/v1/projects?pageNum=1&pageSize=100' -Token $otherToken
$leaked = @($otherList.Body.data.records | Where-Object { $_.id -eq $projectId }).Count
Check '项目列表按用户隔离' ($leaked -eq 0) ("对方可见记录={0}" -f @($otherList.Body.data.records).Count)

# 11) 删除与级联
$delete = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$projectId" -Token $token
Check '删除项目' ($delete.Status -eq 200) ("status={0}" -f $delete.Status)

$afterDelete = Send-Json -Method 'GET' -Path "/api/v1/projects/$projectId" -Token $token
Check '删除后详情返回 40400' ($afterDelete.Status -eq 404 -and $afterDelete.Body.code -eq 40400) ("status={0} code={1}" -f $afterDelete.Status, $afterDelete.Body.code)

$listAfter = Send-Json -Method 'GET' -Path '/api/v1/projects?pageNum=1&pageSize=100' -Token $token
$stillThere = @($listAfter.Body.data.records | Where-Object { $_.id -eq $projectId }).Count
Check '删除后列表不再出现' ($stillThere -eq 0) ("命中={0}" -f $stillThere)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
