# 模型凭据自检脚本（默认百炼，可参数化任意 OpenAI 兼容端点）
# 只做读取型验证：chat 调用 +（可选）embedding 维度校验，不写入任何业务数据。
# 用法：
#   默认：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-bailian.ps1
#   自定义：... -BaseUrl https://api.deepseek.com/v1 -ChatModel deepseek-chat -SkipEmbedding
#   参数优先级：命令行参数 > .env.local/环境变量 > 默认值
# 退出码：0=全部通过，1=有失败项，2=缺少凭据

param(
    [string]$EnvFile = (Join-Path (Split-Path -Parent $PSScriptRoot) '.env.local'),
    [int]$TimeoutSec = 40,
    [string]$BaseUrl,
    [string]$ApiKey,
    [string]$ChatModel,
    [string]$EmbeddingModel,
    [int]$EmbeddingDim = 0,
    [switch]$SkipEmbedding
)

$ErrorActionPreference = 'Stop'
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch { }

function Read-EnvFile {
    param([string]$Path)
    $map = @{}
    if (-not (Test-Path $Path)) { return $map }
    Get-Content -Path $Path -Encoding UTF8 | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#')) {
            $idx = $line.IndexOf('=')
            if ($idx -gt 0) {
                $k = $line.Substring(0, $idx).Trim()
                $v = $line.Substring($idx + 1).Trim().Trim('"').Trim("'")
                if ($k) { $map[$k] = $v }
            }
        }
    }
    return $map
}

function Resolve-Conf {
    param($Map, [string]$Name)
    if ($Map.ContainsKey($Name) -and $Map[$Name]) { return $Map[$Name] }
    $envValue = [Environment]::GetEnvironmentVariable($Name, 'Process')
    if ($envValue) { return $envValue }
    return $null
}

function Get-ErrorDetail {
    param($ErrorRecord)
    $resp = $ErrorRecord.Exception.Response
    if ($null -ne $resp) {
        try {
            $stream = $resp.GetResponseStream()
            $reader = New-Object System.IO.StreamReader($stream)
            $text = $reader.ReadToEnd()
            if ($text.Length -gt 400) { $text = $text.Substring(0, 400) }
            return ("HTTP {0} {1}" -f [int]$resp.StatusCode, $text)
        } catch { }
    }
    return $ErrorRecord.Exception.Message
}

function Invoke-ChatProbe {
    param([string]$BaseUrl, [string]$Key, [string]$Model)
    $payload = @{
        model      = $Model
        messages   = @(@{ role = 'user'; content = 'ping' })
        max_tokens = 16
        stream     = $false
    } | ConvertTo-Json -Depth 6
    $resp = Invoke-RestMethod -Uri "$BaseUrl/chat/completions" -Method Post `
        -Headers @{ Authorization = "Bearer $Key" } `
        -ContentType 'application/json; charset=utf-8' `
        -Body $payload -TimeoutSec $TimeoutSec -ErrorAction Stop
    $choices = @($resp.choices)
    if ($choices.Count -lt 1) { throw '响应中缺少 choices 字段' }
    return $choices[0]
}

function Invoke-EmbeddingProbe {
    param([string]$BaseUrl, [string]$Key, [string]$Model, [int]$Dim)
    $payload = @{
        model      = $Model
        input      = @('knowledge galaxy credential probe')
        dimensions = $Dim
    } | ConvertTo-Json -Depth 5
    $resp = Invoke-RestMethod -Uri "$BaseUrl/embeddings" -Method Post `
        -Headers @{ Authorization = "Bearer $Key" } `
        -ContentType 'application/json; charset=utf-8' `
        -Body $payload -TimeoutSec $TimeoutSec -ErrorAction Stop
    $rows = @($resp.data)
    if ($rows.Count -lt 1) { throw '响应中缺少 data 字段' }
    $vector = @($rows[0].embedding)
    return $vector.Count
}

# ---------- 读取配置 ----------
# ---------- 读取配置：命令行 > .env/环境变量 > 默认 ----------
$cfg = Read-EnvFile -Path $EnvFile
$provider = Resolve-Conf $cfg 'MODEL_PROVIDER'
$apiKey = if ($ApiKey) { $ApiKey } else { Resolve-Conf $cfg 'MODEL_API_KEY' }
$workspaceId = Resolve-Conf $cfg 'MODEL_WORKSPACE_ID'
$chatModel = if ($ChatModel) { $ChatModel } else { Resolve-Conf $cfg 'MODEL_CHAT_MODEL' }
$embModel = if ($EmbeddingModel) { $EmbeddingModel } else { Resolve-Conf $cfg 'MODEL_EMBEDDING_MODEL' }
$embDimRaw = if ($EmbeddingDim -gt 0) { $EmbeddingDim } else { Resolve-Conf $cfg 'MODEL_EMBEDDING_DIM' }
$configuredBase = if ($BaseUrl) { $BaseUrl } else { Resolve-Conf $cfg 'MODEL_BASE_URL' }

if (-not $chatModel) { $chatModel = 'deepseek-v4.1-flash' }
if (-not $embModel) { $embModel = 'text-embedding-v4' }
$embDim = 1024
if ($embDimRaw) { $embDim = [int]$embDimRaw }
# 非百炼端点默认无可用的 embedding 接口，除非显式指定 embedding 模型
$skipEmbedding = $SkipEmbedding.IsPresent
if (-not $skipEmbedding -and $provider -and $provider -ne 'bailian') {
    $skipEmbedding = $true
}

Write-Host '==== 模型凭据自检 ====' -ForegroundColor Cyan
Write-Host ("配置文件     : {0} ({1})" -f $EnvFile, $(if (Test-Path $EnvFile) { '已找到' } else { '不存在，将回退到环境变量' }))
Write-Host ("供应商       : {0}" -f $(if ($provider) { $provider } else { '未指定（默认按百炼域名探测）' }))
Write-Host ("LLM 模型     : {0}" -f $chatModel)
if ($skipEmbedding) {
    Write-Host 'Embedding    : 跳过（非百炼端点或显式 -SkipEmbedding）'
} else {
    Write-Host ("Embedding    : {0} / {1} 维" -f $embModel, $embDim)
}
Write-Host ("Base URL     : {0}" -f $(if ($configuredBase) { $configuredBase } else { '未指定，自动探测百炼地域' }))
Write-Host ("业务空间 ID  : {0}" -f $(if ($workspaceId) { $workspaceId } else { '未提供（可用 DashScope 通用域名验证）' }))

if (-not $apiKey) {
    Write-Host ''
    Write-Host '缺少 MODEL_API_KEY（或 -ApiKey 参数）。请先在 .env.local 中填写，再重新运行：' -ForegroundColor Yellow
    Write-Host '  MODEL_API_KEY=sk-xxxxxxxx'
    Write-Host '  MODEL_WORKSPACE_ID=llm-xxxxxxxx   # 可选，填了会额外校验专属域名'
    exit 2
}

$masked = 'sk-****'
if ($apiKey.Length -ge 8) { $masked = $apiKey.Substring(0, 3) + '****' + $apiKey.Substring($apiKey.Length - 4) }
Write-Host ("API Key      : {0}" -f $masked)

# ---------- 候选域名：显式 BaseURL 优先，否则探测百炼地域 ----------
$candidates = New-Object System.Collections.ArrayList
if ($configuredBase) {
    [void]$candidates.Add(@{ Region = '自定义 BaseURL'; Base = $configuredBase.TrimEnd('/') })
} else {
    [void]$candidates.Add(@{ Region = '华北2-北京 (DashScope)'; Base = 'https://dashscope.aliyuncs.com/compatible-mode/v1' })
    [void]$candidates.Add(@{ Region = '新加坡 (DashScope)'; Base = 'https://dashscope-intl.aliyuncs.com/compatible-mode/v1' })
    if ($workspaceId) {
        [void]$candidates.Add(@{ Region = '华北2-北京 (专属域名)'; Base = "https://$workspaceId.cn-beijing.maas.aliyuncs.com/compatible-mode/v1" })
        [void]$candidates.Add(@{ Region = '新加坡 (专属域名)'; Base = "https://$workspaceId.ap-southeast-1.maas.aliyuncs.com/compatible-mode/v1" })
    }
}

Write-Host ''
Write-Host '---- 第 1 步：探测可用域名并验证 chat ----' -ForegroundColor Cyan
$working = $null
foreach ($item in $candidates) {
    Write-Host ("[尝试] {0}" -f $item.Region)
    try {
        Invoke-ChatProbe -BaseUrl $item.Base -Key $apiKey -Model $chatModel | Out-Null
        Write-Host '  PASS  chat 调用成功' -ForegroundColor Green
        $working = $item
        break
    } catch {
        Write-Host ("  FAIL  {0}" -f (Get-ErrorDetail $_)) -ForegroundColor Yellow
    }
}

if (-not $working) {
    Write-Host ''
    Write-Host '结论：全部域名均失败，凭据或网络不可用。' -ForegroundColor Red
    Write-Host '排查建议：'
    Write-Host '  401 / invalid_api_key  -> Key 错误，或 Key 与地域不匹配（北京 Key 不能用于新加坡域名）'
    Write-Host '  404 / ModelNotFound    -> 该地域未开通该模型，或模型名有误'
    Write-Host '  无法解析主机名         -> 网络/代理问题'
    exit 1
}

Write-Host ''
Write-Host ("可用 Base URL：{0}" -f $working.Base) -ForegroundColor Green
Write-Host '---- 第 2 步：验证 embedding 维度 ----' -ForegroundColor Cyan
if ($skipEmbedding) {
    Write-Host '  SKIP  已跳过 embedding 校验（非百炼端点或显式 -SkipEmbedding）' -ForegroundColor Yellow
} else {
    try {
        $dim = Invoke-EmbeddingProbe -BaseUrl $working.Base -Key $apiKey -Model $embModel -Dim $embDim
        if ($dim -eq $embDim) {
            Write-Host ("  PASS  返回向量维度 = {0}" -f $dim) -ForegroundColor Green
        } else {
            Write-Host ("  FAIL  期望 {0} 维，实际 {1} 维" -f $embDim, $dim) -ForegroundColor Red
            exit 1
        }
    } catch {
        Write-Host ("  FAIL  {0}" -f (Get-ErrorDetail $_)) -ForegroundColor Red
        exit 1
    }
}

Write-Host ''
Write-Host '==== 全部通过 ====' -ForegroundColor Green
Write-Host '把下面配置写入 .env.local（或部署环境变量）：'
Write-Host ("  MODEL_PROVIDER={0}" -f $(if ($provider) { $provider } else { 'bailian' }))
Write-Host ("  MODEL_BASE_URL={0}" -f $working.Base)
Write-Host ("  MODEL_CHAT_MODEL={0}" -f $chatModel)
if (-not $skipEmbedding) {
    Write-Host ("  MODEL_EMBEDDING_MODEL={0}" -f $embModel)
    Write-Host ("  MODEL_EMBEDDING_DIM={0}" -f $embDim)
}
exit 0
