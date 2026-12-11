# 知识图谱草稿链路自检（批次 1 Gate）
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-knowledge-graph-draft.ps1
# 可选：-ProjectId 12 -PaperId 9 -TimeoutSec 300

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [long]$ProjectId = 0,
    [long]$PaperId = 0,
    [int]$TimeoutSec = 300
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(120)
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

function Wait-Task {
    param([long]$TaskId, [string]$Token, [int]$WaitSec)
    $deadline = (Get-Date).AddSeconds($WaitSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/tasks/$TaskId" -Token $Token
        if ($r.Status -eq 200 -and ($r.Body.data.status -eq 'COMPLETED' -or $r.Body.data.status -eq 'FAILED')) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 1500
    }
    return $null
}

Write-Host '==== 知识图谱草稿链路自检 ====' -ForegroundColor Cyan

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = 'demo@research.local'; password = 'Demo@123456' }
$token = $login.Body.data.accessToken
if (-not $token) { Write-Host '登录失败' -ForegroundColor Red; exit 2 }

if ($ProjectId -le 0 -or $PaperId -le 0) {
    $projects = Send-Json -Method 'GET' -Path '/api/v1/projects?pageNum=1&pageSize=50' -Token $token
    foreach ($project in @($projects.Body.data.records)) {
        $papers = Send-Json -Method 'GET' -Path ("/api/v1/projects/{0}/papers?pageNum=1&pageSize=50" -f $project.id) -Token $token
        $parsed = @($papers.Body.data.records | Where-Object { $_.parseStatus -eq 'COMPLETED' }) | Select-Object -First 1
        if ($parsed) { $ProjectId = $project.id; $PaperId = $parsed.paperId; break }
    }
}
Check '定位已解析文献' ($ProjectId -gt 0 -and $PaperId -gt 0) ("projectId={0} paperId={1}" -f $ProjectId, $PaperId)
if ($ProjectId -le 0 -or $PaperId -le 0) { exit 1 }

# 1) 发起任务 + 项目/论文维度幂等
$draft = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/draft" -Token $token -Body @{ paperId = $PaperId }
$taskId = $draft.Body.data.id
Check '发起图谱草稿任务' ($draft.Status -eq 200 -and $taskId -and $draft.Body.data.taskType -eq 'KNOWLEDGE_GRAPH') ("status={0} taskId={1} type={2}" -f $draft.Status, $taskId, $draft.Body.data.taskType)
$again = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/draft" -Token $token -Body @{ paperId = $PaperId }
Check '同项目同论文任务幂等' ($again.Status -eq 200 -and $again.Body.data.id -eq $taskId) ("first={0} second={1}" -f $taskId, $again.Body.data.id)

$final = Wait-Task -TaskId $taskId -Token $token -WaitSec $TimeoutSec
Check '草稿任务完成' ($null -ne $final -and $final.status -eq 'COMPLETED') ("status={0} stage={1} error={2}" -f $final.status, $final.currentStage, $final.errorMessage)

# 2) 节点去重标记
$pending = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=100" -Token $token
$pendingNodes = @($pending.Body.data.records)
$withDedup = @($pendingNodes | Where-Object { $_.dedupStatus })
Check '新节点写入去重标记' ($pendingNodes.Count -ge 1 -and $withDedup.Count -ge 1) ("pending={0} withDedupStatus={1}" -f $pendingNodes.Count, $withDedup.Count)

# 3) 图谱接口：待审核边不被过滤，统计仍只计已确认边
$graphAll = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph?includePendingRelations=true" -Token $token
$edgesAll = @($graphAll.Body.data.edges)
$pendingEdges = @($edgesAll | Where-Object { $_.reviewStatus -eq 'PENDING' })
$approvedEdges = @($edgesAll | Where-Object { $_.reviewStatus -eq 'APPROVED' })
Check '图谱接口返回待审核关系' ($graphAll.Status -eq 200 -and ([int]$graphAll.Body.data.stats.pendingEdgeCount -eq 0 -or $pendingEdges.Count -gt 0)) ("pendingEdges={0} statsPending={1}" -f $pendingEdges.Count, $graphAll.Body.data.stats.pendingEdgeCount)
Check '统计边数只计已确认边' ([int]$graphAll.Body.data.stats.edgeCount -eq $approvedEdges.Count) ("statsEdgeCount={0} approved={1}" -f $graphAll.Body.data.stats.edgeCount, $approvedEdges.Count)

$graphApproved = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/graph" -Token $token
$leaked = @($graphApproved.Body.data.edges | Where-Object { $_.reviewStatus -ne 'APPROVED' })
Check '默认视图不返回候选边' ($graphApproved.Status -eq 200 -and $leaked.Count -eq 0) ("leaked={0}" -f $leaked.Count)

# 4) 候选边证据完整性
if ($pendingEdges.Count -gt 0) {
    $defective = @($pendingEdges | Where-Object {
            -not $_.paperId -or -not $_.evidenceText -or -not $_.judgmentType -or
            ((-not $_.evidencePage) -and (-not $_.evidenceChunkId))
        })
    Check '候选边均带来源论文与证据定位' ($defective.Count -eq 0) ("pending={0} defective={1}" -f $pendingEdges.Count, $defective.Count)
    $inferredLow = @($pendingEdges | Where-Object { $_.judgmentType -eq 'INFERRED' -and [double]$_.confidence -lt 0.75 })
    Check 'INFERRED 边置信度不低于 0.75' ($inferredLow.Count -eq 0) ("inferredLow={0}" -f $inferredLow.Count)
}

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
