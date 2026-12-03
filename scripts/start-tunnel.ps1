# start-tunnel.ps1 -- 用 SSH 反向隧道把本机服务暴露到阿里云（零额外软件）
#
# 原理：
#   本机 ssh -R 15500:127.0.0.1:5500 -R 18080:127.0.0.1:8080 root@阿里云
#   → 阿里云上出现 127.0.0.1:15500（前端）和 127.0.0.1:18080（网关）
#   → 阿里云的 Nginx 反代这两个本地端口，对外提供 80/8080
#
# 特点：
#   - 本机不需要公网 IP（手机热点也行）
#   - 不需要下载 frp/ngrok 等任何工具（Windows 自带 OpenSSH）
#   - 加密传输、心跳保活（30 秒）
#   - **关窗口即断开**，不做开机自启
#
# 用法（仓库根目录）：
#   powershell -File scripts\start-tunnel.ps1
#   powershell -File scripts\start-tunnel.ps1 -Server root@8.159.153.172
param(
    [string]$Server = 'root@8.159.153.172',
    [string]$Key = "$env:USERPROFILE\.ssh\mycloud_aliyun",
    [int]$WebPort = 5500,
    [int]$ApiPort = 8080,
    [string]$PublicHost = '8.159.153.172'
)

$ErrorActionPreference = 'Stop'

Write-Host '=== myCloud 隧道 ===' -ForegroundColor Cyan

# 1. 本机服务是否在跑
foreach ($p in @($WebPort, $ApiPort)) {
    $ok = Test-NetConnection -ComputerName 127.0.0.1 -Port $p -InformationLevel Quiet -WarningAction SilentlyContinue
    if (-not $ok) {
        Write-Host "[错误] 本机 $p 端口没有监听，请先运行：powershell -File scripts\start-all.ps1" -ForegroundColor Red
        exit 1
    }
}

# 2. 密钥是否存在
if (-not (Test-Path $Key)) {
    Write-Host "[错误] 找不到 SSH 密钥：$Key" -ForegroundColor Red
    Write-Host "       生成：ssh-keygen -t ed25519 -f `"$env:USERPROFILE\.ssh\mycloud_aliyun`"" -ForegroundColor Yellow
    exit 1
}

# 3. 服务器是否可达
$serverHost = ($Server -split '@')[-1]
if (-not (Test-NetConnection -ComputerName $serverHost -Port 22 -InformationLevel Quiet -WarningAction SilentlyContinue)) {
    Write-Host "[错误] 连不上 ${serverHost}:22，检查网络或安全组" -ForegroundColor Red
    exit 1
}

Write-Host "本机服务正常（$WebPort / $ApiPort）" -ForegroundColor Green
Write-Host "服务器 $serverHost 可达" -ForegroundColor Green
Write-Host ''
Write-Host '访问地址：' -NoNewline
Write-Host "http://$PublicHost/" -ForegroundColor Cyan -NoNewline
Write-Host '  或  ' -NoNewline
Write-Host "http://$PublicHost`:8080/" -ForegroundColor Cyan
Write-Host '关闭此窗口即断开隧道' -ForegroundColor Yellow
Write-Host ''

# 4. 建立反向隧道（前台运行，Ctrl+C 或关窗口即停）
#    -N                      不执行远程命令，只做转发
#    -R 15500:...            服务器 15500 → 本机 5500（前端）
#    -R 18080:...            服务器 18080 → 本机 8080（网关）
#    ServerAliveInterval     30 秒心跳，防止 NAT/热点把空闲连接掐掉
#    ExitOnForwardFailure    服务器端口被占时立刻报错退出（避免假成功）
ssh -i $Key `
    -o ServerAliveInterval=30 `
    -o ServerAliveCountMax=3 `
    -o ExitOnForwardFailure=yes `
    -o StrictHostKeyChecking=accept-new `
    -N `
    -R "15500:127.0.0.1:$WebPort" `
    -R "18080:127.0.0.1:$ApiPort" `
    $Server

Write-Host ''
Write-Host '隧道已断开' -ForegroundColor Yellow
