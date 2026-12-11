# 知识图谱发布体系自检（批次 2 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-knowledge-graph-publish.ps1
# 可选：-ProjectId 94（缺省自动选取已有已审核节点的项目）

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [long]$ProjectId = 0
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
        $json = $Body | ConvertTo-Json -Depth 8 -Compress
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

Write-Host '==== 知识图谱发布体系自检 ====' -ForegroundColor Cyan

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }

if ($ProjectId -le 0) {
    $projects = Send-Json -Method 'GET' -Path '/api/v1/projects?pageNum=1&pageSize=50' -Token $token
    foreach ($project in @($projects.Body.data.records)) {
        $probe = Send-Json -Method 'GET' -Path ("/api/v1/projects/{0}/knowledge/graph" -f $project.id) -Token $token
        if ($probe.Status -eq 200 -and [int]$probe.Body.data.stats.approvedNodeCount -gt 0) {
            $ProjectId = $project.id
            break
        }
    }
}
if ($ProjectId -le 0) { Write-Host '未找到含已审核节点的项目' -ForegroundColor Red; exit 2 }

# 1) 显式创建并发布基线快照 A
$graphBefore = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph" -Token $token
$statsBefore = $graphBefore.Body.data.stats
$createA = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions" -Token $token -Body @{ changeNote = '自检：发布基线 A' }
$versionA = $createA.Body.data
Check '创建版本快照 A' ($createA.Status -eq 200 -and $versionA.id) ("id={0} v={1} status={2}" -f $versionA.id, $versionA.versionNo, $versionA.publishStatus)
Check '新建版本默认草稿态' ($versionA.publishStatus -eq 'DRAFT' -and -not $versionA.publishedAt) ("publishStatus={0}" -f $versionA.publishStatus)
Check '快照节点数与已审核节点一致' ($versionA.nodeCount -eq [int]$statsBefore.approvedNodeCount) ("snapshot={0} approved={1}" -f $versionA.nodeCount, $statsBefore.approvedNodeCount)
Check '快照关系数与已确认关系一致' ($versionA.edgeCount -eq [int]$statsBefore.edgeCount) ("snapshot={0} approved={1}" -f $versionA.edgeCount, $statsBefore.edgeCount)

$publishA = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions/$($versionA.id)/publish" -Token $token
Check '发布版本 A' ($publishA.Status -eq 200 -and $publishA.Body.data.publishStatus -eq 'PUBLISHED' -and $publishA.Body.data.publishedAt -and $publishA.Body.data.publishedBy) ("status={0} at={1} by={2}" -f $publishA.Body.data.publishStatus, $publishA.Body.data.publishedAt, $publishA.Body.data.publishedBy)

$currentA = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions/published" -Token $token
Check '查询当前已发布版本' ($currentA.Status -eq 200 -and $currentA.Body.data.id -eq $versionA.id) ("publishedId={0}" -f $currentA.Body.data.id)

# 2) 图谱节点与关系的发布状态由快照派生
$graph = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph" -Token $token
$nodes = @($graph.Body.data.nodes)
$edges = @($graph.Body.data.edges)
$publishedNodes = @($nodes | Where-Object { $_.published -eq $true })
$publishedEdges = @($edges | Where-Object { $_.published -eq $true })
$approvedNodes = @($nodes | Where-Object { $_.reviewStatus -eq 'APPROVED' })
$pendingPublished = @($nodes | Where-Object { $_.reviewStatus -ne 'APPROVED' -and $_.published -eq $true })
Check '已审核节点标记为已发布' ($approvedNodes.Count -eq 0 -or $publishedNodes.Count -gt 0) ("approved={0} published={1}" -f $approvedNodes.Count, $publishedNodes.Count)
Check '已确认关系标记为已发布' ($edges.Count -eq 0 -or $publishedEdges.Count -gt 0) ("edges={0} published={1}" -f $edges.Count, $publishedEdges.Count)
Check '待审核节点不会进入发布态' ($pendingPublished.Count -eq 0) ("pendingPublished={0}" -f $pendingPublished.Count)

# 3) 发布新版本后旧版本自动回退，且仍保留发布时间
$createB = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions" -Token $token -Body @{ changeNote = '自检：发布基线 B' }
$versionB = $createB.Body.data
$publishB = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions/$($versionB.id)/publish" -Token $token
Check '发布版本 B' ($publishB.Status -eq 200 -and $publishB.Body.data.publishStatus -eq 'PUBLISHED') ("id={0} status={1}" -f $versionB.id, $publishB.Body.data.publishStatus)

$list = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions" -Token $token
$versions = @($list.Body.data)
$publishedRows = @($versions | Where-Object { $_.publishStatus -eq 'PUBLISHED' })
$oldA = @($versions | Where-Object { $_.id -eq $versionA.id })[0]
Check '同项目仅一个已发布版本' ($publishedRows.Count -eq 1 -and $publishedRows[0].id -eq $versionB.id) ("publishedCount={0} current={1}" -f $publishedRows.Count, $publishedRows[0].id)
Check '旧发布版本回退为草稿' ($oldA.publishStatus -eq 'DRAFT') ("v{0} status={1}" -f $oldA.versionNo, $oldA.publishStatus)
Check '旧版本保留发布时间' ($oldA.publishedAt -ne $null) ("publishedAt={0}" -f $oldA.publishedAt)

$currentB = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph/versions/published" -Token $token
Check '当前已发布版本切换为 B' ($currentB.Body.data.id -eq $versionB.id) ("publishedId={0}" -f $currentB.Body.data.id)

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
