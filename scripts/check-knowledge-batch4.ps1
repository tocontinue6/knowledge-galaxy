# 批次 4 自检：批量审核、去重人工确认、任务阶段与自动触发
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-knowledge-batch4.ps1
# 可选：-ProjectId 94 -PaperId 4（缺省自动选取含已解析文献的项目）

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [long]$ProjectId = 0,
    [long]$PaperId = 0
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(120)
$failures = 0
$suffix = Get-Random -Minimum 10000 -Maximum 99999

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
    param([long]$TaskId, [string]$Token, [int]$TimeoutSec = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Send-Json -Method 'GET' -Path "/api/v1/tasks/$TaskId" -Token $Token
        if ($r.Status -eq 200 -and ($r.Body.data.status -eq 'COMPLETED' -or $r.Body.data.status -eq 'FAILED')) {
            return $r.Body.data
        }
        Start-Sleep -Milliseconds 1200
    }
    return $null
}

function Get-GraphTasks {
    param([string]$Token)
    $r = Send-Json -Method 'GET' -Path '/api/v1/tasks?pageNum=1&pageSize=100' -Token $Token
    return @($r.Body.data.records | Where-Object { $_.taskType -eq 'KNOWLEDGE_GRAPH' })
}

Write-Host '==== 批次 4 自检 ====' -ForegroundColor Cyan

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
if ($ProjectId -le 0 -or $PaperId -le 0) { Write-Host '未找到含已解析文献的项目' -ForegroundColor Red; exit 2 }

# ------------------------------------------------------------------ 1. 节点批量审核
$createdIds = @()
for ($i = 1; $i -le 2; $i++) {
    $r = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge" -Token $token -Body @{
        title = "Batch4 node $suffix-$i"
        content = "Batch4 self-check knowledge content $suffix item $i"
        knowledgeType = 'CONCEPT'
        sources = @(@{ paperId = $PaperId; pageNumber = 1; evidenceText = "batch4 evidence $suffix-$i" })
    }
    $createdIds += $r.Body.data.id
}
$batchApprove = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/batch-review" -Token $token -Body @{
    ids = $createdIds
    action = 'APPROVE'
    note = 'batch4 self-check approve'
}
Check '批量通过知识节点' ($batchApprove.Status -eq 200 -and $batchApprove.Body.data.reviewed -eq 2 -and $batchApprove.Body.data.skipped -eq 0) ("reviewed={0} skipped={1}" -f $batchApprove.Body.data.reviewed, $batchApprove.Body.data.skipped)
$approvedOk = $true
foreach ($id in $createdIds) {
    $detail = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$id" -Token $token
    if ($detail.Body.data.reviewStatus -ne 'APPROVED') { $approvedOk = $false }
}
Check '批量通过后状态为已审核' $approvedOk ("ids={0}" -f ($createdIds -join ','))

$rejectTarget = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge" -Token $token -Body @{
    title = "Batch4 reject $suffix"
    content = "Batch4 reject content $suffix"
    knowledgeType = 'CONCEPT'
}
$rejectId = $rejectTarget.Body.data.id
$badReject = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/batch-review" -Token $token -Body @{
    ids = @($rejectId)
    action = 'REJECT'
    note = ''
}
Check '批量驳回未填原因返回 42200' ($badReject.Status -eq 422 -and $badReject.Body.code -eq 42200) ("status={0} code={1}" -f $badReject.Status, $badReject.Body.code)
$goodReject = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/batch-review" -Token $token -Body @{
    ids = @($rejectId)
    action = 'REJECT'
    note = 'batch4 self-check reject'
}
$rejectedDetail = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$rejectId" -Token $token
Check '批量驳回知识节点' ($goodReject.Status -eq 200 -and $goodReject.Body.data.reviewed -eq 1 -and $rejectedDetail.Body.data.reviewStatus -eq 'REJECTED') ("reviewed={0} status={1}" -f $goodReject.Body.data.reviewed, $rejectedDetail.Body.data.reviewStatus)

# ------------------------------------------------------------------ 2. 关系批量审核
$pendingList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/relations?reviewStatus=PENDING" -Token $token
$pendingRelations = @($pendingList.Body.data)
for ($attempt = 1; $attempt -le 2 -and $pendingRelations.Count -eq 0; $attempt++) {
    # 没有候选关系时先让 AI 推荐一批，保证批量审核有可测数据
    Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/relations/suggest" -Token $token | Out-Null
    Start-Sleep -Seconds 1
    $pendingList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/relations?reviewStatus=PENDING" -Token $token
    $pendingRelations = @($pendingList.Body.data)
}
$relationBatchOk = $false
$relationDetail = ''
if ($pendingRelations.Count -gt 0) {
    $relationId = $pendingRelations[0].id
    $batchRelation = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/relations/batch-review" -Token $token -Body @{
        ids = @($relationId)
        action = 'APPROVE'
        note = 'batch4 self-check relation approve'
    }
    $approvedRelations = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/relations?reviewStatus=APPROVED" -Token $token
    $hit = @($approvedRelations.Body.data | Where-Object { $_.id -eq $relationId }).Count -gt 0
    $relationBatchOk = $batchRelation.Status -eq 200 -and $batchRelation.Body.data.reviewed -eq 1 -and $hit
    $relationDetail = "id=$relationId reviewed=$($batchRelation.Body.data.reviewed)"
} else {
    # 没有待审核关系时验证批量接口的跳过逻辑（已审核记录不重复处理）
    $approvedList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/relations?reviewStatus=APPROVED" -Token $token
    $approvedRows = @($approvedList.Body.data)
    if ($approvedRows.Count -gt 0) {
        $skipTest = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/relations/batch-review" -Token $token -Body @{
            ids = @($approvedRows[0].id)
            action = 'APPROVE'
        }
        $relationBatchOk = $skipTest.Status -eq 200 -and $skipTest.Body.data.reviewed -eq 0 -and $skipTest.Body.data.skipped -eq 1
        $relationDetail = "无待审核关系，跳过逻辑 reviewed=$($skipTest.Body.data.reviewed) skipped=$($skipTest.Body.data.skipped)"
    } else {
        $relationDetail = '项目内无关系可测'
    }
}
Check '批量通过候选关系' $relationBatchOk $relationDetail

# ------------------------------------------------------------------ 3. 去重合并 / 撤销 / 保留独立
# 先等待该项目当前没有进行中的图谱草稿任务，避免新节点未被纳入
$deadline = (Get-Date).AddSeconds(120)
while ((Get-Date) -lt $deadline) {
    $active = @(Get-GraphTasks -Token $token | Where-Object { $_.status -eq 'PENDING' -or $_.status -eq 'RUNNING' })
    if ($active.Count -eq 0) { break }
    Start-Sleep -Milliseconds 1500
}

$pendingNodes = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge?reviewStatus=PENDING&pageNum=1&pageSize=100" -Token $token
$canonical = $null
foreach ($row in @($pendingNodes.Body.data.records)) {
    $detail = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$($row.id)" -Token $token
    if (@($detail.Body.data.sources | Where-Object { $_.paperId -eq $PaperId }).Count -gt 0) {
        $canonical = $detail.Body.data
        break
    }
}
Check '找到可用于去重自检的主节点' ($null -ne $canonical) ("canonicalId={0}" -f ($canonical.id))

$duplicateId = $null
$mergedId = $null
if ($null -ne $canonical) {
    $dupCreate = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge" -Token $token -Body @{
        title = $canonical.title
        content = $canonical.content
        knowledgeType = $canonical.knowledgeType
        sources = @(@{ paperId = $PaperId; pageNumber = 1; evidenceText = "batch4 dedup source $suffix" })
    }
    $duplicateId = $dupCreate.Body.data.id

    $draft = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/knowledge/graph/draft" -Token $token -Body @{ paperId = $PaperId }
    $taskId = $draft.Body.data.id
    $final = Wait-Task -TaskId $taskId -Token $token
    Check '图谱草稿任务完成' ($null -ne $final -and $final.status -eq 'COMPLETED') ("taskId={0} status={1} stage={2}" -f $taskId, $final.status, $final.currentStage)

    $duplicates = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/duplicates" -Token $token
    $candidate = @($duplicates.Body.data | Where-Object { $_.id -eq $duplicateId })[0]
    Check '重复节点被标记并指向主节点' ($null -ne $candidate -and $candidate.duplicateOfId -eq $canonical.id) ("dedupStatus={0} duplicateOfId={1}" -f $candidate.dedupStatus, $candidate.duplicateOfId)

    $before = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$($canonical.id)" -Token $token
    $beforeCount = @($before.Body.data.sources).Count
    $merge = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$duplicateId/dedup/confirm" -Token $token
    $after = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$($canonical.id)" -Token $token
    $afterCount = @($after.Body.data.sources).Count
    $dupGone = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$duplicateId" -Token $token
    Check '合并重复节点并追加来源证据' ($merge.Status -eq 200 -and $afterCount -gt $beforeCount) ("sources {0} -> {1}" -f $beforeCount, $afterCount)
    Check '合并后节点从知识库隐藏' ($dupGone.Status -eq 404) ("status={0}" -f $dupGone.Status)

    $mergedList = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/duplicates?status=MERGED" -Token $token
    $mergedId = @($mergedList.Body.data | Where-Object { $_.id -eq $duplicateId }).Count
    Check '已合并列表可追溯' ($mergedId -gt 0) ("mergedCount={0}" -f $mergedId)

    $undo = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$duplicateId/dedup/undo" -Token $token
    $restored = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$duplicateId" -Token $token
    $restoredCanonical = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$($canonical.id)" -Token $token
    Check '撤销合并恢复节点与来源证据' ($undo.Status -eq 200 -and $restored.Status -eq 200 -and @($restoredCanonical.Body.data.sources).Count -eq $beforeCount) ("restored={0} canonicalSources={1}" -f $restored.Status, @($restoredCanonical.Body.data.sources).Count)

    $dismiss = Send-Json -Method 'POST' -Path "/api/v1/knowledge/$duplicateId/dedup/dismiss" -Token $token
    $dismissed = Send-Json -Method 'GET' -Path "/api/v1/knowledge/$duplicateId" -Token $token
    Check '保留独立清除重复指向' ($dismiss.Status -eq 200 -and $dismissed.Body.data.dedupStatus -eq 'UNIQUE') ("dedupStatus={0}" -f $dismissed.Body.data.dedupStatus)

    # 清理测试节点及其候选关系
    $pendingAfter = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/knowledge/relations?reviewStatus=PENDING" -Token $token
    foreach ($relation in @($pendingAfter.Body.data)) {
        if ($relation.sourceKnowledgeId -eq $duplicateId -or $relation.targetKnowledgeId -eq $duplicateId) {
            Send-Json -Method 'DELETE' -Path "/api/v1/knowledge/relations/$($relation.id)" -Token $token | Out-Null
        }
    }
    Send-Json -Method 'DELETE' -Path "/api/v1/knowledge/$duplicateId" -Token $token | Out-Null
}

foreach ($id in $createdIds) {
    Send-Json -Method 'DELETE' -Path "/api/v1/knowledge/$id" -Token $token | Out-Null
}
Send-Json -Method 'DELETE' -Path "/api/v1/knowledge/$rejectId" -Token $token | Out-Null

# ------------------------------------------------------------------ 4. 自动触发与任务阶段
$papers = Send-Json -Method 'GET' -Path "/api/v1/projects/$ProjectId/papers?pageNum=1&pageSize=100" -Token $token
$paper = @($papers.Body.data.records | Where-Object { $_.parseStatus -eq 'COMPLETED' })[0]
Check '找到已解析项目文献' ($null -ne $paper) ("paperId={0}" -f ($paper.paperId))

if ($null -ne $paper) {
    $beforeTasks = Get-GraphTasks -Token $token
    $maxTaskId = 0
    foreach ($t in $beforeTasks) { if ($t.id -gt $maxTaskId) { $maxTaskId = $t.id } }

    $unlink = Send-Json -Method 'DELETE' -Path "/api/v1/projects/$ProjectId/papers/$($paper.paperId)" -Token $token
    $relink = Send-Json -Method 'POST' -Path "/api/v1/projects/$ProjectId/papers" -Token $token -Body @{ paperId = $paper.paperId }
    Check '重新关联文献' ($unlink.Status -eq 200 -and $relink.Status -eq 200) ("unlink={0} relink={1}" -f $unlink.Status, $relink.Status)

    $autoTask = $null
    $deadline = (Get-Date).AddSeconds(45)
    while ((Get-Date) -lt $deadline) {
        $tasks = Get-GraphTasks -Token $token
        $autoTask = @($tasks | Where-Object { $_.id -gt $maxTaskId -and $_.projectId -eq $ProjectId -and $_.businessId -eq $paper.paperId })[0]
        if ($null -ne $autoTask) { break }
        Start-Sleep -Milliseconds 1200
    }
    Check '关联已解析文献自动创建图谱草稿任务' ($null -ne $autoTask) ("taskId={0}" -f ($autoTask.id))
    if ($null -ne $autoTask) {
        $autoFinal = Wait-Task -TaskId $autoTask.id -Token $token
        Check '自动任务完成并记录阶段' ($null -ne $autoFinal -and $autoFinal.status -eq 'COMPLETED' -and $autoFinal.currentStage -eq 'COMPLETED') ("status={0} stage={1}" -f $autoFinal.status, $autoFinal.currentStage)
    }
}

Write-Host ''
if ($failures -eq 0) { Write-Host '==== 全部通过 ====' -ForegroundColor Green; exit 0 }
Write-Host ("==== 失败 {0} 项 ====" -f $failures) -ForegroundColor Red
exit 1
