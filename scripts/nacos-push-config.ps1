# nacos-push-config.ps1 -- 把 infra/nacos/*.yaml 推送到 Nacos 配置中心
#
# 用途：把「9 个服务共用的数据源 / Redis / MyBatis / 日志 / JWT」配置集中到 Nacos，
#       改配置不必改仓库、重启服务即可生效（Nacos 配置优先级高于 classpath:mycloud-defaults.yaml）。
#
# 用法（仓库根目录执行）：
#   powershell -File scripts\nacos-push-config.ps1                                  # 推送（保留 ${MYSQL_PASSWORD:...} 占位符）
#   powershell -File scripts\nacos-push-config.ps1 -NacosAddr 192.168.177.128:8848
#   powershell -File scripts\nacos-push-config.ps1 -MysqlPassword 'NewPass123!'      # 推送时把密码写死进配置
#   powershell -File scripts\nacos-push-config.ps1 -Get                              # 只查看远端当前配置
#   powershell -File scripts\nacos-push-config.ps1 -DryRun                           # 只打印将要推送的内容
param(
    [string]$NacosAddr = '192.168.177.128:8848',
    [string]$DataId = 'mycloud-common.yaml',
    [string]$Group = 'MYCLOUD',
    [string]$File,
    [string]$MysqlPassword,
    [switch]$Get,
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $File) { $File = Join-Path $repoRoot 'infra\nacos\mycloud-common.yaml' }
if (-not (Test-Path $File)) { throw "找不到配置文件：$File" }

$base = "http://$NacosAddr/nacos/v1/cs/configs"

function Test-NacosReady {
    $url = "http://$NacosAddr/nacos/v1/console/health/readiness"
    try {
        $r = Invoke-RestMethod $url -TimeoutSec 8
        if ("$r" -match 'OK') { return $true }
    } catch { }
    return $false
}

if (-not (Test-NacosReady)) {
    throw "Nacos 不可达：$NacosAddr（先启动 Nacos，参考 docs/NACOS.md / infra/docker-compose.yml）"
}

if ($Get) {
    $url = "$base" + "?dataId=$DataId&group=$Group"
    try {
        $content = Invoke-RestMethod $url -TimeoutSec 10
        Write-Output "# ---- $Group / $DataId ----"
        Write-Output $content
    } catch {
        throw "读取失败（可能尚未推送过）：$($_.Exception.Message)"
    }
    exit 0
}

$content = [System.IO.File]::ReadAllText($File, [System.Text.UTF8Encoding]::new($false))
if ($MysqlPassword) {
    $content = [regex]::Replace($content, '\$\{MYSQL_PASSWORD:[^}]*\}', $MysqlPassword)
    Write-Output '已将 ${MYSQL_PASSWORD:...} 替换为 -MysqlPassword 提供的值'
}

if ($DryRun) {
    Write-Output "# ---- 将推送到 $Group / $DataId（$File）----"
    Write-Output $content
    exit 0
}

# 用 curl 的 --data-urlencode 发送，避免 PowerShell 表单编码把中文/特殊字符弄坏；
# 临时文件必须是无 BOM 的 UTF-8，否则 BOM 会变成配置内容的第一行
$tmp = Join-Path $env:TEMP ("mycloud-nacos-{0}.yaml" -f ([guid]::NewGuid().ToString('N')))
[System.IO.File]::WriteAllText($tmp, $content, [System.Text.UTF8Encoding]::new($false))
try {
    $resp = curl.exe -s -X POST $base `
        --data-urlencode "dataId=$DataId" `
        --data-urlencode "group=$Group" `
        --data-urlencode "type=yaml" `
        --data-urlencode "content@$tmp"
    if ("$resp".Trim() -ne 'true') {
        throw "推送失败，Nacos 返回：$resp"
    }
} finally {
    Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue
}

# 回读校验
$verify = Invoke-RestMethod -Uri ($base + "?dataId=$DataId&group=$Group") -TimeoutSec 10
$localLen = $content.Length
$remoteLen = "$verify".Length
Write-Output ("推送成功：{0} / {1}（本地 {2} 字符，远端 {3} 字符）" -f $Group, $DataId, $localLen, $remoteLen)
Write-Output '提示：已启动的服务需要重启才会读到新配置（本项目未开启 /actuator/refresh 自动刷新）'
