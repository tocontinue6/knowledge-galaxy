# P8 联合验收脚本（功能层面，不停止 Neo4j 容器；故障与恢复演练见 drill-p8-recovery.ps1）
# 覆盖：健康与 Neo4j、投影对账、图谱协议与紧急回退、Agent 同时使用图谱/证据/个人记忆、
#       记忆跨项目隔离、知识质量控制门禁、个人记忆基础复核。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-p8-joint-acceptance.ps1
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
$client.Timeout = [TimeSpan]::FromSeconds(180)
$script:failures = 0
$script:cleanupMemories = New-Object System.Collections.ArrayList
$script:cleanupKnowledge = New-Object System.Collections.ArrayList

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

function Get-LatestRoute {
    param([string]$Token, [long]$Project)
    $r = Send-Json -Method 'GET' -Path ("/api/v1/admin/graph-projection/route-logs?projectId={0}&pageSize=3" -f $Project) -Token $Token
    if ($r.Status -eq 200 -and $r.Body.code -eq 200 -and @($r.Body.data.records).Count -gt 0) {
        return @($r.Body.data.records)[0]
    }
    return $null
}

function Get-ProjectDetail {
    param([string]$Token, [long]$Project)
    $r = Send-Json -Method 'GET' -Path ("/api/v1/admin/graph-projection/projects/{0}" -f $Project) -Token $Token
    if ($r.Status -eq 200 -and $r.Body.code -eq 200) { return $r.Body.data }
    return $null
}

function Wait-Run {
    param([string]$Token, [long]$RunId, [int]$TimeoutSeconds = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $r = Send-Json -Method 'GET' -Path ("/api/v1/agent/runs/{0}" -f $RunId) -Token $Token
        if ($r.Status -eq 200 -and $r.Body.code -eq 200) {
            $status = $r.Body.data.status
            if (@('COMPLETED', 'FAILED', 'CANCELLED', 'WAITING_USER_CONFIRMATION') -contains $status) {
                return $r.Body.data
            }
        }
    }
    return $null
}

Write-Host '==== P8 联合验收（功能层面） ====' -ForegroundColor Cyan

# 0) 服务就绪
$health = Send-Json -Method 'GET' -Path '/actuator/health'
if ($health.Status -ne 200 -or -not $health.Body -or $health.Body.status -ne 'UP') {
    Write-Host ("服务未就绪：status={0} raw={1}" -f $health.Status, $health.Raw) -ForegroundColor Red
    exit 2
}
Check '服务健康' $true 'health=UP'
$neo4jState = if ($health.Body.components -and $health.Body.components.neo4j) { $health.Body.components.neo4j.details.neo4j } else { $null }
Check 'Neo4j 健康检查' ($neo4jState -eq 'UP') ("neo4j={0}" -f $neo4jState)

$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $AdminEmail; password = $AdminPassword }
Check '管理员登录' ($login.Status -eq 200 -and $login.Body.code -eq 200) ("status={0}" -f $login.Status)
if ($login.Status -ne 200 -or $login.Body.code -ne 200) { exit 1 }
$token = $login.Body.data.accessToken

try {
    # 1) 投影状态与对账
    Write-Host ''
    Write-Host '-- 图谱投影与路由 --' -ForegroundColor Cyan
    $proj = Get-ProjectDetail -Token $token -Project $ProjectId
    Check '项目投影状态 READY' ($null -ne $proj -and $proj.status -eq 'READY') ("status={0}" -f $proj.status)
    $reconcile = Send-Json -Method 'POST' -Path ("/api/v1/admin/graph-projection/projects/{0}/reconcile" -f $ProjectId) -Body $null -Token $token
    $reconcileOk = ($reconcile.Status -eq 200 -and $reconcile.Body.code -eq 200 -and $reconcile.Body.data.remainingDiff -eq 0 -and $reconcile.Body.data.selfCheckPassed -eq $true)
    Check '项目对账通过' $reconcileOk ("remainingDiff={0} selfCheckPassed={1}" -f $reconcile.Body.data.remainingDiff, $reconcile.Body.data.selfCheckPassed)

    # 2) 图谱查询走 Neo4j 且协议结构
    $graphPath = ("/api/v1/projects/{0}/knowledge/graph?limit=50" -f $ProjectId)
    $g1 = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $graphOk = ($g1.Status -eq 200 -and $g1.Body.code -eq 200 -and $null -ne $g1.Body.data)
    Check '图谱查询可用' $graphOk ("status={0}" -f $g1.Status)
    $baselineNodes = @($g1.Body.data.nodes).Count
    $baselineEdges = @($g1.Body.data.edges).Count
    $shape1 = ($g1.Body.data.PSObject.Properties.Name | Sort-Object) -join ','
    $nodeKeys1 = if ($baselineNodes -gt 0) { (@($g1.Body.data.nodes)[0].PSObject.Properties.Name | Sort-Object) -join ',' } else { '' }
    $route1 = Get-LatestRoute -Token $token -Project $ProjectId
    Check 'READY 项目查询路由到 Neo4j' ($null -ne $route1 -and $route1.actualEngine -eq 'NEO4J' -and $route1.fallback -eq $false) ("engine={0} fallback={1} nodes={2} edges={3}" -f $route1.actualEngine, $route1.fallback, $baselineNodes, $baselineEdges)

    # 3) 紧急回退开关：协议不变、回退 MySQL、可恢复 Neo4j
    $emOn = Send-Json -Method 'POST' -Path '/api/v1/admin/graph-projection/emergency-fallback' -Body @{ enabled = $true } -Token $token
    Check '开启紧急回退' ($emOn.Status -eq 200 -and $emOn.Body.code -eq 200) ("status={0}" -f $emOn.Status)
    Start-Sleep -Seconds 6
    $g2 = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $shape2 = if ($g2.Body -and $g2.Body.data) { ($g2.Body.data.PSObject.Properties.Name | Sort-Object) -join ',' } else { '' }
    $nodeKeys2 = if (@($g2.Body.data.nodes).Count -gt 0) { (@($g2.Body.data.nodes)[0].PSObject.Properties.Name | Sort-Object) -join ',' } else { '' }
    $route2 = Get-LatestRoute -Token $token -Project $ProjectId
    Check '紧急回退后协议结构不变' ($g2.Status -eq 200 -and $shape2 -eq $shape1 -and $nodeKeys2 -eq $nodeKeys1 -and @($g2.Body.data.nodes).Count -eq $baselineNodes) ("shapeSame={0} nodes={1}" -f ($shape2 -eq $shape1), @($g2.Body.data.nodes).Count)
    Check '紧急回退路由到 MySQL 并记录原因' ($null -ne $route2 -and $route2.actualEngine -eq 'MYSQL' -and $route2.fallback -eq $true -and $route2.fallbackReason -eq 'EMERGENCY') ("engine={0} reason={1}" -f $route2.actualEngine, $route2.fallbackReason)
    $emOff = Send-Json -Method 'POST' -Path '/api/v1/admin/graph-projection/emergency-fallback' -Body @{ enabled = $false } -Token $token
    Check '关闭紧急回退' ($emOff.Status -eq 200 -and $emOff.Body.code -eq 200) ("status={0}" -f $emOff.Status)
    Start-Sleep -Seconds 6
    $g3 = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $route3 = Get-LatestRoute -Token $token -Project $ProjectId
    Check '关闭回退后恢复 Neo4j' ($route3.actualEngine -eq 'NEO4J' -and $route3.fallback -eq $false -and @($g3.Body.data.nodes).Count -eq $baselineNodes) ("engine={0} fallback={1}" -f $route3.actualEngine, $route3.fallback)

    # 4) 联合问答：图谱知识 + 论文证据 + 个人记忆
    Write-Host ''
    Write-Host '-- 联合问答（图谱 + 证据 + 记忆） --' -ForegroundColor Cyan
    $mBehavior = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'BEHAVIOR_RULE'; scope = 'GLOBAL'; content = '回答开头必须先用【结论】二字标注' } -Token $token
    $mAnswer = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'ANSWER_PREFERENCE'; scope = 'GLOBAL'; content = '回答尽量分点列出' } -Token $token
    $mProject = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'PROJECT_CONTEXT'; scope = 'PROJECT'; projectId = $ProjectId; content = '本项目重点关注多视图聚类方法' } -Token $token
    $mOther = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'PROJECT_CONTEXT'; scope = 'PROJECT'; projectId = 96; content = '项目96专属上下文不应注入本项目' } -Token $token
    $memoriesCreated = @($mBehavior, $mAnswer, $mProject, $mOther) | Where-Object { $_.Status -eq 200 -and $_.Body.code -eq 200 }
    Check '创建临时记忆（4 类范围）' ($memoriesCreated.Count -eq 4) ("created={0}" -f $memoriesCreated.Count)
    $idBehavior = $mBehavior.Body.data.id
    $idAnswer = $mAnswer.Body.data.id
    $idProject = $mProject.Body.data.id
    $idOther = $mOther.Body.data.id
    foreach ($id in @($idBehavior, $idAnswer, $idProject, $idOther)) { $null = $script:cleanupMemories.Add($id) }

    $scoped = Send-Json -Method 'GET' -Path ("/api/v1/memories?projectId={0}" -f $ProjectId) -Token $token
    $scopedIds = @($scoped.Body.data | ForEach-Object { [long]$_.id })
    Check '项目记忆按项目过滤' ($scopedIds -contains $idProject -and -not ($scopedIds -contains $idOther)) ("ids={0}" -f ($scopedIds -join ','))

    $gAfterMemory = Send-Json -Method 'GET' -Path $graphPath -Token $token
    Check '记忆不进入图谱' (@($gAfterMemory.Body.data.nodes).Count -eq $baselineNodes -and -not ($gAfterMemory.Raw.Contains('回答开头必须')) -and -not ($gAfterMemory.Raw.Contains('项目96专属上下文'))) ("nodes={0}" -f @($gAfterMemory.Body.data.nodes).Count)

    $sent = Send-Json -Method 'POST' -Path ("/api/v1/conversations/{0}/messages" -f $ConversationId) -Body @{ content = '请先用知识图谱工具检索本项目知识实体及其关系，再结合论文原文证据，说明本项目的主要研究方法；回答开头按我的要求标注。' } -Token $token
    Check '发送联合问答' ($sent.Status -eq 200 -and $sent.Body.code -eq 200 -and $sent.Body.data.runId -gt 0) ("status={0} message={1}" -f $sent.Status, $sent.Body.message)
    $runId = $sent.Body.data.runId
    $run = Wait-Run -Token $token -RunId $runId -TimeoutSeconds 180
    Check '联合问答运行完成' ($null -ne $run -and $run.status -eq 'COMPLETED') ("status={0} error={1}" -f $run.status, $run.errorMessage)
    if ($null -ne $run) {
        $memoryIds = @($run.memoryIds | ForEach-Object { [long]$_ })
        Check '个人记忆注入（含全局与当前项目，排除其他项目）' (($memoryIds -contains $idBehavior) -and ($memoryIds -contains $idAnswer) -and ($memoryIds -contains $idProject) -and -not ($memoryIds -contains $idOther)) ("memoryIds={0}" -f ($memoryIds -join ','))
        $answer = [string]$run.content
        $hasMarker = $answer.Contains('【结论】')
        Check '回答体现记忆行为规则' $hasMarker ("containsMarker={0}" -f $hasMarker)
        $toolNames = @($run.toolCalls | ForEach-Object { $_.toolName })
        $graphTools = @('search_entities', 'get_entity_neighborhood', 'find_relation_paths', 'get_relation_detail', 'explore_cross_paper', 'list_entity_evidence')
        $usedGraph = @($toolNames | Where-Object { $graphTools -contains $_ })
        Check 'Agent 使用图谱工具' ($usedGraph.Count -gt 0) ("tools={0}" -f ($toolNames -join ','))
        $citations = @($run.citations)
        Check 'Agent 携带论文证据引用' ($citations.Count -ge 1) ("citations={0}" -f $citations.Count)
        $citationText = ($citations | ForEach-Object { [string]$_.evidenceText }) -join ' '
        $cleanCitations = (-not ($citationText.Contains('回答开头必须')) -and -not ($citationText.Contains('回答尽量分点列出')))
        Check '记忆未污染引用证据' $cleanCitations ("cleanCitations={0}" -f $cleanCitations)
        Check '运行轨迹包含计划/证据/断言' ($null -ne $run.plan -and $null -ne $run.evidence -and $null -ne $run.claims) ("plan={0} evidence={1} claims={2}" -f ($null -ne $run.plan), ($null -ne $run.evidence), ($null -ne $run.claims))
        Write-Host ("  INFO  联合问答：tools=[{0}] citations={1} memoryIds=[{2}] answerChars={3}" -f ($toolNames -join ','), $citations.Count, ($memoryIds -join ','), $answer.Length) -ForegroundColor Yellow
    }

    # 5) 知识质量控制门禁
    Write-Host ''
    Write-Host '-- 知识质量控制 --' -ForegroundColor Cyan
    $stamp = Get-Date -Format 'HHmmss'
    $kTitle = "P8验收临时知识-$stamp"
    $kCreate = Send-Json -Method 'POST' -Path ("/api/v1/projects/{0}/knowledge" -f $ProjectId) -Body @{ title = $kTitle; content = '初始内容（待审核）'; knowledgeType = 'CONCEPT' } -Token $token
    Check '新建知识默认 PENDING' ($kCreate.Status -eq 200 -and $kCreate.Body.code -eq 200 -and $kCreate.Body.data.reviewStatus -eq 'PENDING') ("status={0} review={1}" -f $kCreate.Status, $kCreate.Body.data.reviewStatus)
    $knowledgeId = $kCreate.Body.data.id
    $null = $script:cleanupKnowledge.Add($knowledgeId)
    $kEdit = Send-Json -Method 'PUT' -Path ("/api/v1/knowledge/{0}" -f $knowledgeId) -Body @{ title = $kTitle; content = '纠错后内容（仍需审核）'; knowledgeType = 'CONCEPT'; correctionNote = 'P8验收纠错说明' } -Token $token
    Check '纠错编辑后仍为 PENDING' ($kEdit.Status -eq 200 -and $kEdit.Body.code -eq 200 -and $kEdit.Body.data.reviewStatus -eq 'PENDING') ("status={0} review={1}" -f $kEdit.Status, $kEdit.Body.data.reviewStatus)
    $kHistory = Send-Json -Method 'GET' -Path ("/api/v1/knowledge/{0}/history" -f $knowledgeId) -Token $token
    Check '纠错写入历史追溯' ($kHistory.Status -eq 200 -and @($kHistory.Body.data).Count -ge 1) ("history={0}" -f @($kHistory.Body.data).Count)
    $keyword = [uri]::EscapeDataString($kTitle)
    $approvedBefore = Send-Json -Method 'GET' -Path ("/api/v1/knowledge?projectId={0}&reviewStatus=APPROVED&keyword={1}&pageNum=1&pageSize=10" -f $ProjectId, $keyword) -Token $token
    $beforeIds = @($approvedBefore.Body.data.records | ForEach-Object { [long]$_.id })
    Check '未审核知识不进入正式知识' (-not ($beforeIds -contains $knowledgeId)) ("approvedIds={0}" -f ($beforeIds -join ','))
    $kApprove = Send-Json -Method 'POST' -Path ("/api/v1/knowledge/{0}/approve" -f $knowledgeId) -Body @{ note = 'P8验收审核通过' } -Token $token
    Check '审核通过后转为 APPROVED' ($kApprove.Status -eq 200 -and $kApprove.Body.data.reviewStatus -eq 'APPROVED') ("status={0} review={1}" -f $kApprove.Status, $kApprove.Body.data.reviewStatus)
    $approvedAfter = Send-Json -Method 'GET' -Path ("/api/v1/knowledge?projectId={0}&reviewStatus=APPROVED&keyword={1}&pageNum=1&pageSize=10" -f $ProjectId, $keyword) -Token $token
    $afterIds = @($approvedAfter.Body.data.records | ForEach-Object { [long]$_.id })
    Check '审核通过后进入正式知识' ($afterIds -contains $knowledgeId) ("approvedIds={0}" -f ($afterIds -join ','))

    # 6) 个人记忆基础复核
    Write-Host ''
    Write-Host '-- 个人记忆管理复核 --' -ForegroundColor Cyan
    $mCreate = Send-Json -Method 'POST' -Path '/api/v1/memories' -Body @{ memoryType = 'ANSWER_PREFERENCE'; scope = 'GLOBAL'; content = 'P8验收临时记忆-待编辑' } -Token $token
    $tempId = $mCreate.Body.data.id
    $null = $script:cleanupMemories.Add($tempId)
    $mUpdate = Send-Json -Method 'PUT' -Path ("/api/v1/memories/{0}" -f $tempId) -Body @{ content = 'P8验收临时记忆-已编辑' } -Token $token
    $mDisable = Send-Json -Method 'POST' -Path ("/api/v1/memories/{0}/disable" -f $tempId) -Body $null -Token $token
    $mEnable = Send-Json -Method 'POST' -Path ("/api/v1/memories/{0}/enable" -f $tempId) -Body $null -Token $token
    $mFeedbacks = Send-Json -Method 'GET' -Path ("/api/v1/memories/{0}/feedbacks" -f $tempId) -Token $token
    $actions = @($mFeedbacks.Body.data | ForEach-Object { $_.action })
    $memCrudOk = ($mCreate.Status -eq 200 -and $mUpdate.Status -eq 200 -and $mDisable.Status -eq 200 -and $mEnable.Status -eq 200 -and ($actions -contains 'CONFIRM') -and ($actions -contains 'EDIT') -and ($actions -contains 'DISABLE') -and ($actions -contains 'ENABLE'))
    Check '记忆增改启停与历史' $memCrudOk ("actions={0}" -f ($actions -join ','))
} finally {
    # 清理：临时记忆软删、临时知识软删
    foreach ($id in $script:cleanupMemories) {
        $null = Send-Json -Method 'DELETE' -Path ("/api/v1/memories/{0}" -f $id) -Token $token
    }
    foreach ($id in $script:cleanupKnowledge) {
        $null = Send-Json -Method 'DELETE' -Path ("/api/v1/knowledge/{0}" -f $id) -Token $token
    }
    # 等待投影事件处理完，确认图谱节点数回到基线
    $deadline = (Get-Date).AddSeconds(40)
    while ((Get-Date) -lt $deadline) {
        $p = Get-ProjectDetail -Token $token -Project $ProjectId
        if ($p -and $p.pendingEvents -eq 0) { break }
        Start-Sleep -Seconds 2
    }
    Start-Sleep -Seconds 2
    $gFinal = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $finalNodes = @($gFinal.Body.data.nodes).Count
    Check '清理后图谱节点数回到基线' ($finalNodes -eq $baselineNodes) ("final={0} baseline={1}" -f $finalNodes, $baselineNodes)
}

Write-Host ''
Write-Host ("P8 联合验收完成：FAIL={0}" -f $script:failures) -ForegroundColor Cyan
if ($script:failures -gt 0) { exit 1 }
exit 0
