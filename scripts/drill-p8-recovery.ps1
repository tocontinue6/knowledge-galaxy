# P8 备份恢复与故障演练脚本（会短暂停止 Neo4j 容器并清空/重建项目 94 图投影，仅用于 dev/test 验收）
# 演练内容：
#   1. MySQL 备份并导入临时库校验（不触碰正式库）；
#   2. Neo4j 备份（neo4j-admin database dump）；
#   3. Neo4j 停止故障：健康仍 UP、图查询回退 MySQL、Agent 问答仍可用、重启后数据不丢；
#   4. Neo4j 备份恢复（restore-neo4j.ps1）并校验节点数一致；
#   5. 模拟 Neo4j 数据丢失后由 MySQL 全量重建、对账并恢复 Neo4j 查询。
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/drill-p8-recovery.ps1
# 退出码：0=全部通过，1=有失败项，2=服务未就绪
param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$AdminEmail = 'admin@research.local',
    [string]$AdminPassword = 'Admin@123456',
    [long]$ProjectId = 94,
    [long]$ConversationId = 126,
    [string]$ContainerName = 'researchos-neo4j'
)

$ErrorActionPreference = 'Stop'
$OutputEncoding = New-Object System.Text.UTF8Encoding($false)
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(180)
$root = Split-Path -Parent $PSScriptRoot
$script:failures = 0
$drillDb = ''
$mysqlExe = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'

function Read-EnvMap {
    param([string]$Path)
    $map = @{}
    if (Test-Path $Path) {
        Get-Content -Path $Path -Encoding UTF8 | ForEach-Object {
            $line = $_.Trim()
            if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
                $idx = $line.IndexOf('=')
                $key = $line.Substring(0, $idx).Trim()
                $value = $line.Substring($idx + 1).Trim().Trim('"').Trim("'")
                if ($key) { $map[$key] = $value }
            }
        }
    }
    return $map
}
$appEnv = Read-EnvMap (Join-Path $root '.env.local')
$neo4jEnv = Read-EnvMap (Join-Path $root 'deploy\neo4j\.env.neo4j')
$dbHost = if ($appEnv.ContainsKey('DB_HOST')) { $appEnv['DB_HOST'] } else { '127.0.0.1' }
$dbPort = if ($appEnv.ContainsKey('DB_PORT')) { $appEnv['DB_PORT'] } else { '3306' }
$dbUser = if ($appEnv.ContainsKey('DB_USERNAME')) { $appEnv['DB_USERNAME'] } else { 'root' }
$dbPass = if ($appEnv.ContainsKey('DB_PASSWORD')) { $appEnv['DB_PASSWORD'] } else { '' }
$dbName = if ($appEnv.ContainsKey('DB_NAME')) { $appEnv['DB_NAME'] } else { 'research_os_dev' }
$env:MYSQL_PWD = $dbPass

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

function Invoke-MysqlText {
    param([string]$Database, [string]$Sql, [switch]$Tabular)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $args = @('-h', $dbHost, '-P', $dbPort, '-u', $dbUser, '--default-character-set=utf8mb4')
        if ($Tabular) { $args += '-t' } else { $args += @('-N', '-B') }
        if ($Database) { $args += $Database }
        $out = $Sql | & $mysqlExe @args 2>&1
        return @{ Code = $LASTEXITCODE; Output = @($out | ForEach-Object { [string]$_ }) }
    } finally {
        $ErrorActionPreference = $prev
    }
}

function Invoke-Cypher {
    param([string]$Query)
    $user = if ($neo4jEnv.ContainsKey('NEO4J_USER')) { $neo4jEnv['NEO4J_USER'] } else { 'neo4j' }
    $pass = $neo4jEnv['NEO4J_PASSWORD']
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = & docker exec $ContainerName cypher-shell -u $user -p $pass $Query 2>&1
        return @{ Code = $LASTEXITCODE; Output = @($out | ForEach-Object { [string]$_ }) }
    } finally {
        $ErrorActionPreference = $prev
    }
}

function Get-CypherNodeCount {
    $r = Invoke-Cypher 'MATCH (n) RETURN count(n) AS nodes'
    if ($r.Code -ne 0) { return -1 }
    $numbers = @($r.Output | Where-Object { $_ -match '^\d+$' })
    if ($numbers.Count -gt 0) { return [long]$numbers[-1] }
    return -1
}

function Get-Health {
    return Send-Json -Method 'GET' -Path '/actuator/health'
}

function Get-Neo4jState {
    $h = Get-Health
    if ($h.Body -and $h.Body.components -and $h.Body.components.neo4j -and $h.Body.components.neo4j.details) {
        return $h.Body.components.neo4j.details.neo4j
    }
    return $null
}

function Wait-Neo4jHealth {
    param([string]$Target, [int]$TimeoutSeconds = 120)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $state = Get-Neo4jState
        if ($state -eq $Target) { return $true }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Get-ProjectDetail {
    param([string]$Token, [long]$Project)
    $r = Send-Json -Method 'GET' -Path ("/api/v1/admin/graph-projection/projects/{0}" -f $Project) -Token $Token
    if ($r.Status -eq 200 -and $r.Body.code -eq 200) { return $r.Body.data }
    return $null
}

function Wait-ProjectStatus {
    param([string]$Token, [long]$Project, [string]$Target, [int]$TimeoutSeconds = 150)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $p = Get-ProjectDetail -Token $Token -Project $Project
        if ($p -and $p.status -eq $Target) { return $p }
        Start-Sleep -Seconds 3
    }
    return $null
}

function Get-LatestRoute {
    param([string]$Token, [long]$Project)
    $r = Send-Json -Method 'GET' -Path ("/api/v1/admin/graph-projection/route-logs?projectId={0}&pageSize=3" -f $Project) -Token $Token
    if ($r.Status -eq 200 -and $r.Body.code -eq 200 -and @($r.Body.data.records).Count -gt 0) {
        return @($r.Body.data.records)[0]
    }
    return $null
}

function Wait-Run {
    param([string]$Token, [long]$RunId, [int]$TimeoutSeconds = 180)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $r = Send-Json -Method 'GET' -Path ("/api/v1/agent/runs/{0}" -f $RunId) -Token $Token
        if ($r.Status -eq 200 -and $r.Body.code -eq 200) {
            if (@('COMPLETED', 'FAILED', 'CANCELLED', 'WAITING_USER_CONFIRMATION') -contains $r.Body.data.status) {
                return $r.Body.data
            }
        }
    }
    return $null
}

function Invoke-Docker {
    param([string[]]$DockerArgs)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = & docker @DockerArgs 2>&1
        return @{ Code = $LASTEXITCODE; Output = @($out | ForEach-Object { [string]$_ }) }
    } finally {
        $ErrorActionPreference = $prev
    }
}

Write-Host '==== P8 备份恢复与故障演练 ====' -ForegroundColor Cyan

# 0) 服务就绪与基线
$health = Get-Health
if ($health.Status -ne 200 -or -not $health.Body -or $health.Body.status -ne 'UP') {
    Write-Host ("服务未就绪：status={0} raw={1}" -f $health.Status, $health.Raw) -ForegroundColor Red
    exit 2
}
$login = Send-Json -Method 'POST' -Path '/api/v1/auth/login' -Body @{ email = $AdminEmail; password = $AdminPassword }
if ($login.Status -ne 200 -or $login.Body.code -ne 200) {
    Write-Host '管理员登录失败，终止演练' -ForegroundColor Red
    exit 2
}
$token = $login.Body.data.accessToken
$graphPath = ("/api/v1/projects/{0}/knowledge/graph?limit=50" -f $ProjectId)
$proj0 = Get-ProjectDetail -Token $token -Project $ProjectId
Check '演练前项目投影 READY' ($null -ne $proj0 -and $proj0.status -eq 'READY') ("status={0}" -f $proj0.status)
$g0 = Send-Json -Method 'GET' -Path $graphPath -Token $token
$baselineNodes = @($g0.Body.data.nodes).Count
$baselineEdges = @($g0.Body.data.edges).Count
$cypherBefore = Get-CypherNodeCount
Check '基线数据采集' ($baselineNodes -gt 0 -and $cypherBefore -gt 0) ("graphNodes={0} graphEdges={1} neo4jNodes={2}" -f $baselineNodes, $baselineEdges, $cypherBefore)

try {
    # 1) MySQL 备份与临时库恢复
    Write-Host ''
    Write-Host '-- 1. MySQL 备份与恢复校验 --' -ForegroundColor Cyan
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'backup-db.ps1')
    $backupCode = $LASTEXITCODE
    $sqlFile = Get-ChildItem -Path (Join-Path $root 'database\backup\dev') -Filter '*.sql' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Check 'MySQL 备份生成' ($backupCode -eq 0 -and $null -ne $sqlFile -and $sqlFile.Length -gt 0) ("file={0} sizeKB={1}" -f $sqlFile.Name, [math]::Round($sqlFile.Length / 1KB, 1))
    $tail = Get-Content -Path $sqlFile.FullName -Tail 3 -Encoding UTF8
    $hasDumpMark = [bool]($tail -match 'Dump completed')
    Check 'MySQL 备份完整标记' $hasDumpMark ("DumpCompleted={0}" -f $hasDumpMark)

    $stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
    $drillDb = "research_os_drill_$stamp"
    $create = Invoke-MysqlText -Database '' -Sql "CREATE DATABASE $drillDb DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
    Check '创建恢复校验临时库' ($create.Code -eq 0) ($create.Output -join ' ')
    $sqlText = Get-Content -Path $sqlFile.FullName -Raw -Encoding UTF8
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $importOut = $sqlText | & $mysqlExe -h $dbHost -P $dbPort -u $dbUser --default-character-set=utf8mb4 $drillDb 2>&1
    $importCode = $LASTEXITCODE
    $ErrorActionPreference = $prev
    Check 'MySQL 备份导入临时库' ($importCode -eq 0) ("exit={0}" -f $importCode)

    $tablesDev = (Invoke-MysqlText -Database $dbName -Sql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$dbName';").Output[0]
    $tablesDrill = (Invoke-MysqlText -Database '' -Sql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$drillDb';").Output[0]
    Check '临时库表数量一致' ($tablesDev -eq $tablesDrill -and $tablesDev -gt 0) ("dev={0} drill={1}" -f $tablesDev, $tablesDrill)
    $keyTables = @('sys_user', 'biz_project', 'biz_knowledge_item', 'biz_user_memory', 'biz_memory_candidate', 'biz_graph_outbox', 'biz_graph_projection')
    $countMismatch = @()
    foreach ($table in $keyTables) {
        $devCount = (Invoke-MysqlText -Database $dbName -Sql "SELECT COUNT(*) FROM $table;").Output[0]
        $drillCount = (Invoke-MysqlText -Database '' -Sql "SELECT COUNT(*) FROM $drillDb.$table;").Output[0]
        if ($devCount -ne $drillCount) { $countMismatch += "$table(dev=$devCount,drill=$drillCount)" }
    }
    Check '关键表行数一致' ($countMismatch.Count -eq 0) (($countMismatch -join ', ') + ' keyTables=' + $keyTables.Count)

    $drop = Invoke-MysqlText -Database '' -Sql "DROP DATABASE IF EXISTS $drillDb;"
    Check '清理临时库' ($drop.Code -eq 0) ("exit={0}" -f $drop.Code)
    $drillDb = ''

    # 2) Neo4j 备份
    Write-Host ''
    Write-Host '-- 2. Neo4j 备份 --' -ForegroundColor Cyan
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'backup-neo4j.ps1')
    $neoBackupCode = $LASTEXITCODE
    $dumpFile = Get-ChildItem -Path (Join-Path $root 'deploy\neo4j\backups') -Filter '*.dump' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Check 'Neo4j 备份生成' ($neoBackupCode -eq 0 -and $null -ne $dumpFile -and $dumpFile.Length -gt 0) ("file={0} sizeKB={1}" -f $dumpFile.Name, [math]::Round($dumpFile.Length / 1KB, 1))
    $upAfterBackup = Wait-Neo4jHealth -Target 'UP' -TimeoutSeconds 120
    Check '备份后 Neo4j 恢复连接' $upAfterBackup ("neo4j={0}" -f (Get-Neo4jState))

    # 3) Neo4j 故障回退演练
    Write-Host ''
    Write-Host '-- 3. Neo4j 故障回退演练 --' -ForegroundColor Cyan
    $stop = Invoke-Docker -DockerArgs @('stop', $ContainerName)
    Check '停止 Neo4j 容器' ($stop.Code -eq 0) ($stop.Output -join ' ')
    $down = Wait-Neo4jHealth -Target 'DOWN' -TimeoutSeconds 30
    $hDown = Get-Health
    Check 'Neo4j 停止后应用整体仍 UP' ($hDown.Status -eq 200 -and $hDown.Body.status -eq 'UP' -and $down) ("health={0} neo4j={1}" -f $hDown.Body.status, (Get-Neo4jState))
    $gDown = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $routeDown = Get-LatestRoute -Token $token -Project $ProjectId
    Check 'Neo4j 故障时图查询回退 MySQL' ($gDown.Status -eq 200 -and $gDown.Body.code -eq 200 -and @($gDown.Body.data.nodes).Count -eq $baselineNodes -and $routeDown.actualEngine -eq 'MYSQL' -and $routeDown.fallback -eq $true) ("nodes={0} engine={1} reason={2}" -f @($gDown.Body.data.nodes).Count, $routeDown.actualEngine, $routeDown.fallbackReason)

    $sentDown = Send-Json -Method 'POST' -Path ("/api/v1/conversations/{0}/messages" -f $ConversationId) -Body @{ content = '请简要说明本项目的主要研究方法。' } -Token $token
    $runDown = if ($sentDown.Status -eq 200 -and $sentDown.Body.code -eq 200) { Wait-Run -Token $token -RunId $sentDown.Body.data.runId -TimeoutSeconds 180 } else { $null }
    Check 'Neo4j 故障时 Agent 问答仍可用' ($null -ne $runDown -and $runDown.status -eq 'COMPLETED') ("status={0} error={1}" -f $runDown.status, $runDown.errorMessage)

    $start = Invoke-Docker -DockerArgs @('start', $ContainerName)
    Check '重新启动 Neo4j 容器' ($start.Code -eq 0) ($start.Output -join ' ')
    $upAgain = Wait-Neo4jHealth -Target 'UP' -TimeoutSeconds 120
    Check 'Neo4j 重启后健康恢复' $upAgain ("neo4j={0}" -f (Get-Neo4jState))
    # 容器刚重启时连接池可能有陈旧连接，允许短暂重试直至路由回到 Neo4j
    $gUp = $null
    $routeUp = $null
    $routeDeadline = (Get-Date).AddSeconds(30)
    while ((Get-Date) -lt $routeDeadline) {
        $gUp = Send-Json -Method 'GET' -Path $graphPath -Token $token
        $routeUp = Get-LatestRoute -Token $token -Project $ProjectId
        if ($routeUp -and $routeUp.actualEngine -eq 'NEO4J' -and $routeUp.fallback -eq $false) { break }
        Start-Sleep -Seconds 2
    }
    Check '重启后数据持久化且路由回 Neo4j' ($routeUp.actualEngine -eq 'NEO4J' -and $routeUp.fallback -eq $false -and @($gUp.Body.data.nodes).Count -eq $baselineNodes) ("engine={0} fallback={1} nodes={2}" -f $routeUp.actualEngine, $routeUp.fallback, @($gUp.Body.data.nodes).Count)

    # 4) Neo4j 备份恢复
    Write-Host ''
    Write-Host '-- 4. Neo4j 备份恢复演练 --' -ForegroundColor Cyan
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'restore-neo4j.ps1') -DumpFile $dumpFile.FullName
    $restoreCode = $LASTEXITCODE
    Check 'Neo4j 备份恢复执行' ($restoreCode -eq 0) ("exit={0}" -f $restoreCode)
    $upAfterRestore = Wait-Neo4jHealth -Target 'UP' -TimeoutSeconds 120
    Check '恢复后 Neo4j 健康 UP' $upAfterRestore ("neo4j={0}" -f (Get-Neo4jState))
    $cypherAfterRestore = Get-CypherNodeCount
    Check '恢复后节点数与备份时一致' ($cypherAfterRestore -eq $cypherBefore) ("before={0} after={1}" -f $cypherBefore, $cypherAfterRestore)
    $gRestored = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $routeRestored = Get-LatestRoute -Token $token -Project $ProjectId
    Check '恢复后图查询走 Neo4j 且结果一致' ($routeRestored.actualEngine -eq 'NEO4J' -and @($gRestored.Body.data.nodes).Count -eq $baselineNodes) ("engine={0} nodes={1}" -f $routeRestored.actualEngine, @($gRestored.Body.data.nodes).Count)

    # 5) 模拟数据丢失后由 MySQL 全量重建
    Write-Host ''
    Write-Host '-- 5. MySQL 重建恢复演练 --' -ForegroundColor Cyan
    $wipe = Invoke-Cypher 'MATCH (n) DETACH DELETE n'
    Check '模拟 Neo4j 数据丢失' ($wipe.Code -eq 0 -and (Get-CypherNodeCount) -eq 0) ("exit={0} nodes={1}" -f $wipe.Code, (Get-CypherNodeCount))
    $rebuild = Send-Json -Method 'POST' -Path ("/api/v1/admin/graph-projection/projects/{0}/rebuild" -f $ProjectId) -Body $null -Token $token
    Check '触发项目级重建' ($rebuild.Status -eq 200 -and $rebuild.Body.code -eq 200) ("status={0} message={1}" -f $rebuild.Status, $rebuild.Body.message)
    $ready = Wait-ProjectStatus -Token $token -Project $ProjectId -Target 'READY' -TimeoutSeconds 150
    Check '重建后项目回到 READY' ($null -ne $ready) ("status={0}" -f $(if ($ready) { $ready.status } else { 'timeout' }))
    $reconcile = Send-Json -Method 'POST' -Path ("/api/v1/admin/graph-projection/projects/{0}/reconcile" -f $ProjectId) -Body $null -Token $token
    Check '重建后对账通过' ($reconcile.Status -eq 200 -and $reconcile.Body.code -eq 200 -and $reconcile.Body.data.remainingDiff -eq 0 -and $reconcile.Body.data.selfCheckPassed -eq $true) ("remainingDiff={0} selfCheck={1}" -f $reconcile.Body.data.remainingDiff, $reconcile.Body.data.selfCheckPassed)
    $gRebuilt = Send-Json -Method 'GET' -Path $graphPath -Token $token
    $routeRebuilt = Get-LatestRoute -Token $token -Project $ProjectId
    $rebuiltNodes = @($gRebuilt.Body.data.nodes).Count
    $rebuiltEdges = @($gRebuilt.Body.data.edges).Count
    Check 'MySQL 重建后图谱完整恢复' ($routeRebuilt.actualEngine -eq 'NEO4J' -and $routeRebuilt.fallback -eq $false -and $rebuiltNodes -eq $baselineNodes -and $rebuiltEdges -eq $baselineEdges) ("engine={0} nodes={1}/{2} edges={3}/{4}" -f $routeRebuilt.actualEngine, $rebuiltNodes, $baselineNodes, $rebuiltEdges, $baselineEdges)
} finally {
    # 兜底：确保容器运行、临时库清理
    $running = (Invoke-Docker -DockerArgs @('inspect', '-f', '{{.State.Running}}', $ContainerName)).Output
    if ($running -and ($running[0].Trim() -ne 'true')) {
        $null = Invoke-Docker -DockerArgs @('start', $ContainerName)
        $null = Wait-Neo4jHealth -Target 'UP' -TimeoutSeconds 120
    }
    if ($drillDb) {
        $null = Invoke-MysqlText -Database '' -Sql "DROP DATABASE IF EXISTS $drillDb;"
    }
}

Write-Host ''
Write-Host ("P8 演练完成：FAIL={0}" -f $script:failures) -ForegroundColor Cyan
if ($script:failures -gt 0) { exit 1 }
exit 0
