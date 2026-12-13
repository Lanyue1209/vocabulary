# 把 vocab_mcp\server.py 打包成单文件 exe，产物在 mcp\dist\vocab-mcp.exe
# 用法：在 PowerShell 里执行  powershell -ExecutionPolicy Bypass -File mcp\build_exe.ps1
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$py = Join-Path $PSScriptRoot ".venv\Scripts\python.exe"
if (-not (Test-Path $py)) {
    Write-Host "未找到 .venv，正在创建..."
    py -3.12 -m venv (Join-Path $PSScriptRoot ".venv")
}

Write-Host "安装依赖..."
& $py -m pip install --upgrade pip --quiet
& $py -m pip install -r (Join-Path $PSScriptRoot "requirements.txt") --quiet
& $py -m pip install pyinstaller --quiet
if ($LASTEXITCODE -ne 0) { throw "依赖安装失败" }

Write-Host "开始打包..."
& $py -m PyInstaller `
    --onefile `
    --name vocab-mcp `
    --copy-metadata mcp `
    --copy-metadata mcp_types `
    --distpath (Join-Path $PSScriptRoot "dist") `
    --workpath (Join-Path $PSScriptRoot "build\pyinstaller") `
    --specpath (Join-Path $PSScriptRoot "build") `
    --noconfirm `
    (Join-Path $PSScriptRoot "vocab_mcp\server.py")
if ($LASTEXITCODE -ne 0) { throw "打包失败" }

Copy-Item (Join-Path $PSScriptRoot "config.example.json") (Join-Path $PSScriptRoot "dist\config.example.json") -Force

Write-Host ""
Write-Host "完成：$PSScriptRoot\dist\vocab-mcp.exe"
Write-Host "分享给朋友时，发 dist 里的 vocab-mcp.exe 和 config.example.json 即可。"
