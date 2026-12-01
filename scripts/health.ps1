# health.ps1 -- myCloud 服务自检：9 个 /actuator/health + 前端 5500 + 网关鉴权
#
# 用法：
#   powershell -File scripts\health.ps1
#   powershell -File scripts\health.ps1 -WebPort 5500 -IncludeSwagger
param(
    [int]$WebPort = 5500,
    [switch]$IncludeSwagger
)

$ProgressPreference = 'SilentlyContinue'
$failed = 0

Write-Output '--- 服务健康 ---'
# 8080 网关、8081-8088 业务服务、8090 搜索服务
foreach ($port in (8080..8088 + 8090)) {
    try {
        $body = Invoke-RestMethod "http://127.0.0.1:$port/actuator/health" -TimeoutSec 5
        $status = $body.status
        Write-Output ("{0} -> {1}" -f $port, $status)
        if ($status -ne 'UP') { $failed++ }
    } catch {
        Write-Output ("{0} -> DOWN ({1})" -f $port, $_.Exception.Message.Split([Environment]::NewLine)[0])
        $failed++
    }
}

Write-Output '--- 前端 ---'
try {
    $resp = Invoke-WebRequest "http://127.0.0.1:$WebPort/index.html" -UseBasicParsing -TimeoutSec 5
    Write-Output ("{0} -> {1}" -f $WebPort, $resp.StatusCode)
} catch {
    Write-Output ("{0} -> DOWN ({1})" -f $WebPort, $_.Exception.Message.Split([Environment]::NewLine)[0])
    $failed++
}

Write-Output '--- 网关鉴权（不带 token 应为 401）---'
try {
    Invoke-WebRequest 'http://127.0.0.1:8080/user/me' -UseBasicParsing -TimeoutSec 5 | Out-Null
    Write-Output '8080 /user/me -> 200（异常：本应 401）'
    $failed++
} catch {
    $code = [int]$_.Exception.Response.StatusCode
    Write-Output ("8080 /user/me -> {0}" -f $code)
    if ($code -ne 401) { $failed++ }
}

if ($IncludeSwagger) {
    Write-Output '--- 接口文档 ---'
    foreach ($port in 8081..8088) {
        try {
            $resp = Invoke-WebRequest "http://127.0.0.1:$port/v3/api-docs" -UseBasicParsing -TimeoutSec 10
            Write-Output ("{0} /v3/api-docs -> {1}" -f $port, $resp.StatusCode)
        } catch {
            Write-Output ("{0} /v3/api-docs -> FAIL" -f $port)
            $failed++
        }
    }
}

Write-Output ''
if ($failed -eq 0) {
    Write-Output 'ALL OK'
    exit 0
}
Write-Output "FAILED: $failed 项"
exit 1
