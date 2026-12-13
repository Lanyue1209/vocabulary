# 背单词 MCP 一键安装：复制 exe、写 config.json、自检手机连通性和令牌。
# 用法（由 AI 助手执行）：
#   powershell -ExecutionPolicy Bypass -File install.ps1 -BaseUrl "http://192.168.1.7:8721" -Token "xxxx"
param(
    [Parameter(Mandatory = $true)][string]$BaseUrl,
    [Parameter(Mandatory = $true)][string]$Token,
    [string]$InstallDir = (Join-Path $env:LOCALAPPDATA "vocab-mcp")
)

$ErrorActionPreference = "Stop"

function Fail($msg) {
    Write-Host ""
    Write-Host "RESULT: FAIL - $msg"
    exit 1
}

$BaseUrl = $BaseUrl.Trim().TrimEnd('/')
if ($BaseUrl -notmatch '^https?://') {
    Fail "BaseUrl 必须以 http:// 开头，例如 http://192.168.1.7:8721（当前值：$BaseUrl）"
}
if ([string]::IsNullOrWhiteSpace($Token)) { Fail "Token 是空的" }
if ($Token -match '\s') { Fail "Token 里混入了空格或换行，请重新复制一次" }

$srcExe = Join-Path $PSScriptRoot "vocab-mcp.exe"
if (-not (Test-Path $srcExe)) {
    Fail "找不到 $srcExe。请把 install.ps1 和 vocab-mcp.exe 放在同一个文件夹里再运行"
}

Write-Host "1/3 安装到 $InstallDir"
New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
$exe = Join-Path $InstallDir "vocab-mcp.exe"
Copy-Item $srcExe $exe -Force

# 必须不带 BOM，否则 server.py 里的 json 解析会失败
$cfgPath = Join-Path $InstallDir "config.json"
$cfgText = [ordered]@{ VOCAB_BASE_URL = $BaseUrl; VOCAB_TOKEN = $Token } | ConvertTo-Json
[IO.File]::WriteAllText($cfgPath, $cfgText, [Text.UTF8Encoding]::new($false))

Write-Host "2/3 检查手机连通性和令牌"
try {
    $health = Invoke-RestMethod -Uri "$BaseUrl/api/health" `
        -Headers @{ Authorization = "Bearer $Token" } -TimeoutSec 10
} catch {
    $code = $null
    if ($_.Exception.Response) { $code = [int]$_.Exception.Response.StatusCode }
    if ($code -eq 401) {
        Fail "令牌无效（401）。请在手机 App 的「Agent 接入」页重新复制令牌，或点「重置」后复制新令牌"
    }
    Fail "连不上 $BaseUrl 。请确认：手机和电脑连同一个 WiFi、App 正在运行、「允许电脑连接」已打开。原始错误：$($_.Exception.Message)"
}
Write-Host ("   手机连通 OK：" + ($health | ConvertTo-Json -Compress -Depth 5))

Write-Host "3/3 检查 exe 能否正常启动"
$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = $exe
$psi.RedirectStandardInput = $true
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.UseShellExecute = $false
$psi.CreateNoWindow = $true
$proc = [System.Diagnostics.Process]::Start($psi)
$probe = '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"install-check","version":"1"}}}'
$proc.StandardInput.WriteLine($probe)
$proc.StandardInput.Flush()
$reader = $proc.StandardOutput.ReadLineAsync()
if (-not $reader.Wait(60000)) {
    $proc.Kill()
    Fail "exe 启动后 60 秒没有响应，可能被杀毒软件拦截了"
}
$line = $reader.Result
$proc.Kill()
if ($line -notmatch '"serverInfo"') {
    Fail "exe 返回了非 MCP 响应：$line"
}
Write-Host "   exe 启动 OK"

$exeJson = $exe.Replace('\', '\\')
$snippet = @(
    '{'
    '  "mcpServers": {'
    '    "vocabulary": {'
    '      "command": "' + $exeJson + '",'
    '      "args": [],'
    '      "env": {}'
    '    }'
    '  }'
    '}'
) -join "`n"

Write-Host ""
Write-Host "RESULT: OK"
Write-Host "EXE: $exe"
Write-Host "CONFIG: $cfgPath"
Write-Host ""
Write-Host "把下面这段加到你自己的客户端 MCP 配置里（路径已写成绝对路径，不要改）："
Write-Host $snippet
Write-Host ""
Write-Host "可选：如果装了 Claude Code，也可以直接执行"
Write-Host "  claude mcp add vocabulary -- `"$exe`""
Write-Host ""
Write-Host "加完配置需要重启一次客户端才会加载 vocabulary 工具。"
