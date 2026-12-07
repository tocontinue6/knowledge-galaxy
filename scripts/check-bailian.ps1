# 百炼（阿里云 Model Studio）凭据自检脚本
# 只做读取型验证：chat 调用 + embedding 维度校验，不写入任何业务数据。
# 用法：
#   1) 复制根目录 .env.example 为 .env.local，填写 MODEL_API_KEY（可选 MODEL_WORKSPACE_ID）
#   2) powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-bailian.ps1
# 退出码：0=全部通过，1=有失败项，2=缺少凭据

param(
    [string]$EnvFile = (Join-Path (Split-Path -Parent $PSScriptRoot) '.env.local'),
    [int]$TimeoutSec = 40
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
$cfg = Read-EnvFile -Path $EnvFile
$apiKey = Resolve-Conf $cfg 'MODEL_API_KEY'
$workspaceId = Resolve-Conf $cfg 'MODEL_WORKSPACE_ID'
$chatModel = Resolve-Conf $cfg 'MODEL_CHAT_MODEL'
$embModel = Resolve-Conf $cfg 'MODEL_EMBEDDING_MODEL'
$embDimRaw = Resolve-Conf $cfg 'MODEL_EMBEDDING_DIM'

if (-not $chatModel) { $chatModel = 'deepseek-v4.1-flash' }
if (-not $embModel) { $embModel = 'text-embedding-v4' }
$embDim = 1024
if ($embDimRaw) { $embDim = [int]$embDimRaw }

Write-Host '==== 百炼凭据自检 ====' -ForegroundColor Cyan
Write-Host ("配置文件     : {0} ({1})" -f $EnvFile, $(if (Test-Path $EnvFile) { '已找到' } else { '不存在，将回退到环境变量' }))
Write-Host ("LLM 模型     : {0}" -f $chatModel)
Write-Host ("Embedding    : {0} / {1} 维" -f $embModel, $embDim)
Write-Host ("业务空间 ID  : {0}" -f $(if ($workspaceId) { $workspaceId } else { '未提供（可用 DashScope 通用域名验证）' }))

if (-not $apiKey) {
    Write-Host ''
    Write-Host '缺少 MODEL_API_KEY。请先在 .env.local 中填写，再重新运行：' -ForegroundColor Yellow
    Write-Host '  MODEL_API_KEY=sk-xxxxxxxx'
    Write-Host '  MODEL_WORKSPACE_ID=llm-xxxxxxxx   # 可选，填了会额外校验专属域名'
    exit 2
}

$masked = 'sk-****'
if ($apiKey.Length -ge 8) { $masked = $apiKey.Substring(0, 3) + '****' + $apiKey.Substring($apiKey.Length - 4) }
Write-Host ("API Key      : {0}" -f $masked)

# ---------- 候选域名（按键的地域自动探测） ----------
$candidates = New-Object System.Collections.ArrayList
[void]$candidates.Add(@{ Region = '华北2-北京 (DashScope)'; Base = 'https://dashscope.aliyuncs.com/compatible-mode/v1' })
[void]$candidates.Add(@{ Region = '新加坡 (DashScope)'; Base = 'https://dashscope-intl.aliyuncs.com/compatible-mode/v1' })
if ($workspaceId) {
    [void]$candidates.Add(@{ Region = '华北2-北京 (专属域名)'; Base = "https://$workspaceId.cn-beijing.maas.aliyuncs.com/compatible-mode/v1" })
    [void]$candidates.Add(@{ Region = '新加坡 (专属域名)'; Base = "https://$workspaceId.ap-southeast-1.maas.aliyuncs.com/compatible-mode/v1" })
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

Write-Host ''
Write-Host '==== 全部通过 ====' -ForegroundColor Green
Write-Host '把下面两行写入 .env.local（或部署环境变量）即可：'
Write-Host ("  MODEL_BASE_URL={0}" -f $working.Base)
Write-Host ("  MODEL_CHAT_MODEL={0}" -f $chatModel)
Write-Host ("  MODEL_EMBEDDING_MODEL={0}" -f $embModel)
Write-Host ("  MODEL_EMBEDDING_DIM={0}" -f $embDim)
exit 0
