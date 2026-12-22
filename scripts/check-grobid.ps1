# GROBID 服务存活与提取自检
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-grobid.ps1
#      powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-grobid.ps1 -PdfPath "D:\knowledge-galaxy\引用论文测试样本\01_xxx.pdf"
param(
    [string]$BaseUrl = 'http://127.0.0.1:8070',
    [string]$PdfPath = ''
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(180)

function Test-GrobidAlive {
    try {
        $response = $client.GetAsync("$BaseUrl/api/isalive").Result
        $text = $response.Content.ReadAsStringAsync().Result
        if ([int]$response.StatusCode -eq 200 -and $text.Trim().ToLowerInvariant() -eq 'true') {
            return $true
        }
        Write-Host "存活检查返回异常：HTTP $([int]$response.StatusCode) body=$text"
        return $false
    } catch {
        Write-Host "存活检查请求失败：$($_.Exception.Message)"
        return $false
    }
}

if (-not (Test-GrobidAlive)) {
    Write-Host 'GROBID 存活检查失败'
    exit 1
}
Write-Host "GROBID 存活检查通过：$BaseUrl/api/isalive"

if (-not $PdfPath) {
    exit 0
}
if (-not (Test-Path -LiteralPath $PdfPath)) {
    Write-Host "测试 PDF 不存在：$PdfPath"
    exit 1
}

$content = New-Object System.Net.Http.MultipartFormDataContent
$stream = [System.IO.File]::OpenRead($PdfPath)
try {
    $fileContent = New-Object System.Net.Http.StreamContent($stream)
    $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/pdf')
    $content.Add($fileContent, 'input', [System.IO.Path]::GetFileName($PdfPath))
    # GROBID 0.9.x 的全文本参数通过 multipart 表单字段传递，不是 URL 查询参数
    $content.Add((New-Object System.Net.Http.StringContent('1')), 'includeRawCitations')
    $content.Add((New-Object System.Net.Http.StringContent('0')), 'consolidateHeader')
    $content.Add((New-Object System.Net.Http.StringContent('0')), 'consolidateCitations')

    $url = "$BaseUrl/api/processFulltextDocument"
    $response = $client.PostAsync($url, $content).Result
    $tei = $response.Content.ReadAsStringAsync().Result
    if ([int]$response.StatusCode -ne 200 -or [string]::IsNullOrWhiteSpace($tei)) {
        Write-Host "提取失败：HTTP $([int]$response.StatusCode) bodyLength=$($tei.Length)"
        exit 1
    }
    $biblCount = ([regex]::Matches($tei, '<biblStruct\b')).Count
    $rawCount = ([regex]::Matches($tei, '<note\b[^>]*type="raw_reference"')).Count
    Write-Host "提取成功：TEI 长度 $($tei.Length)，biblStruct=$biblCount，raw_reference=$rawCount"
} finally {
    $stream.Dispose()
    $content.Dispose()
    $client.Dispose()
}
