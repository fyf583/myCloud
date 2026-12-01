# start-all.ps1 -- 一键启动 myCloud 本地依赖（Redis / 前端静态服务 / 8 个业务服务 / 网关）
#
# 用法（仓库根目录或任意目录执行均可）：
#   scripts\start-all.ps1                                   # 本地直连模式（Nacos 关闭，默认）
#   scripts\start-all.ps1 -Nacos                            # 启用 Nacos 服务发现（默认 192.168.177.128:8848）
#   scripts\start-all.ps1 -Nacos -NacosAddr 192.168.177.128:8848
#   scripts\start-all.ps1 -LogDir D:\myCloud\logs            # 自定义日志目录（默认 <仓库>/logs）
#   scripts\start-all.ps1 -SkipRedis -SkipWeb                # 只启动 9 个 Java 服务
#
# 启动后自检：
#   powershell -File scripts\health.ps1
param(
    [switch]$Nacos,
    [string]$NacosAddr = '192.168.177.128:8848',
    [string]$RepoRoot,
    [string]$LogDir,
    # Redis 可执行文件：优先读环境变量 MYCLOUD_REDIS_EXE，否则在常见安装位置里探测
    [string]$RedisPath = $env:MYCLOUD_REDIS_EXE,
    [string]$RedisConf,
    [int]$WebPort = 5500,
    [switch]$SkipRedis,
    [switch]$SkipWeb,
    [switch]$SkipCommonInstall,
    # MySQL 密码：优先本参数，其次环境变量 MYSQL_PASSWORD，最后读 <仓库>/secrets/local.env
    [string]$MysqlPassword
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

# 脚本位于 <仓库>/scripts，仓库根 = scripts 的父目录（不再硬编码 D:\myProject\...）
if (-not $RepoRoot) { $RepoRoot = Split-Path -Parent $PSScriptRoot }
if (-not (Test-Path (Join-Path $RepoRoot 'pom.xml'))) {
    throw "找不到 $RepoRoot\pom.xml，请用 -RepoRoot 指定仓库根目录"
}
if (-not $LogDir) { $LogDir = Join-Path $RepoRoot 'logs' }
if (-not $RedisPath) {
    $RedisPath = @(
        'D:\BaiduNetdiskDownload\Redis\redis-server.exe',
        'C:\Program Files\Redis\redis-server.exe'
    ) | Where-Object { Test-Path $_ } | Select-Object -First 1
}
if ($RedisPath -and -not $RedisConf) {
    $RedisConf = Join-Path (Split-Path -Parent $RedisPath) 'redis.windows.conf'
}

# 本机密钥：-MysqlPassword 最优先；其余任意 KEY=VALUE 从 secrets/local.env 载入并注入子进程
if ($MysqlPassword) {
    $env:MYSQL_PASSWORD = $MysqlPassword
    Write-Output 'mysql: password from -MysqlPassword'
}
$secretsFile = Join-Path $RepoRoot 'secrets\local.env'
if (Test-Path $secretsFile) {
    $loaded = @()
    foreach ($line in Get-Content -LiteralPath $secretsFile -Encoding UTF8) {
        if ($line -match '^\s*#') { continue }
        if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
            $name = $Matches[1]
            $value = $Matches[2]
            # 命令行/环境变量里已有的值优先，不覆盖
            if (-not [Environment]::GetEnvironmentVariable($name)) {
                Set-Item -Path "Env:$name" -Value $value
                $loaded += $name
            }
        }
    }
    if ($loaded.Count -gt 0) {
        Write-Output ("secrets: 从 secrets/local.env 载入 " + ($loaded -join ', '))
    }
}
if ($env:MYSQL_PASSWORD) {
    Write-Output 'mysql: password 已就绪'
} else {
    Write-Output 'mysql: 未提供密码（-MysqlPassword / 环境变量 / secrets/local.env），本地模式会连不上库'
}
if ($env:MQ_ENABLED -eq 'true') {
    $mqHost = if ($env:MQ_HOST) { $env:MQ_HOST } else { 'localhost' }
    $mqPort = if ($env:MQ_PORT) { $env:MQ_PORT } else { '5672' }
    Write-Output ("mq: enabled ({0}:{1})" -f $mqHost, $mqPort)
} else {
    Write-Output 'mq: disabled（设置 MQ_ENABLED=true 后才会向 RabbitMQ 发搜索事件）'
}

$mvnCmd = Get-Command mvn.cmd -ErrorAction SilentlyContinue
if (-not $mvnCmd) { $mvnCmd = Get-Command mvn -ErrorAction SilentlyContinue }
if (-not $mvnCmd) { throw '找不到 mvn，请先安装 Maven 并把 bin 加入 PATH' }
$mvn = $mvnCmd.Source

if (-not (Test-Path $LogDir)) { New-Item -ItemType Directory -Path $LogDir | Out-Null }
Write-Output "repo : $RepoRoot"
Write-Output "logs : $LogDir"

function Test-PortListening([int]$Port) {
    return [bool](Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
}

# 0. 可选：Nacos 服务发现（默认关闭；开启后网关走 lb://，8 个服务注册到 Nacos）
if ($Nacos) {
    $nacosHost = ($NacosAddr -split ':')[0]
    $nacosPort = [int](($NacosAddr -split ':')[1])
    $httpOk = Test-NetConnection -ComputerName $nacosHost -Port $nacosPort -WarningAction SilentlyContinue -InformationLevel Quiet
    $grpcOk = Test-NetConnection -ComputerName $nacosHost -Port ($nacosPort + 1000) -WarningAction SilentlyContinue -InformationLevel Quiet
    if (-not $httpOk -or -not $grpcOk) {
        throw "Nacos 不可达：$NacosAddr（HTTP $nacosPort=$httpOk，gRPC $($nacosPort + 1000)=$grpcOk）。请先在虚拟机启动 Nacos（参考 docs/NACOS.md / scripts/nacos-vm-setup.sh）"
    }
    $env:NACOS_ENABLED = 'true'
    $env:NACOS_ADDR = $NacosAddr
    $env:SPRING_PROFILES_ACTIVE = 'nacos'
    # 配置中心：在共享默认配置之后追加 Nacos 配置（后加载的优先级更高，可覆盖数据源/密码等）
    $env:SPRING_CONFIG_IMPORT = 'optional:classpath:mycloud-defaults.yaml,optional:nacos:mycloud-common.yaml?group=MYCLOUD'
    Write-Output "nacos: enabled ($NacosAddr) - 服务注册 + 网关 lb:// + 配置中心 mycloud-common.yaml"
} else {
    Remove-Item Env:NACOS_ENABLED -ErrorAction SilentlyContinue
    Remove-Item Env:NACOS_ADDR -ErrorAction SilentlyContinue
    Remove-Item Env:SPRING_PROFILES_ACTIVE -ErrorAction SilentlyContinue
    Remove-Item Env:SPRING_CONFIG_IMPORT -ErrorAction SilentlyContinue
    Write-Output 'nacos: disabled (本地直连，配置来自 classpath:mycloud-defaults.yaml)'
}

# 1. 先安装 common：其它 9 个模块依赖本地仓库里的 myCloud-common jar。
#    改过 common（RedisKeys / ImageMagic 等）却没 install，运行期会报 NoClassDefFoundError。
if ($SkipCommonInstall) {
    Write-Output 'common: skipped (-SkipCommonInstall)'
} else {
    Write-Output 'common: installing...'
    & $mvn -B -q -f (Join-Path $RepoRoot 'myCloud-common\pom.xml') install '-Dmaven.test.skip=true'
    if ($LASTEXITCODE -ne 0) { throw 'myCloud-common 安装失败，请先修编译错误' }
    Write-Output 'common: installed'
}

# 2. Redis（user-service 存 token / 验证码，网关校验会话是否仍有效）
if ($SkipRedis) {
    Write-Output 'redis: skipped (-SkipRedis)'
} elseif (Test-PortListening 6379) {
    Write-Output 'redis: already running'
} elseif (-not (Test-Path $RedisPath)) {
    Write-Output 'redis: 未找到 redis-server.exe（可用 -RedisPath 指定，或设置 MYCLOUD_REDIS_EXE），请手动启动 Redis'
} else {
    Start-Process -FilePath $RedisPath -ArgumentList $RedisConf -WorkingDirectory (Split-Path -Parent $RedisPath) `
        -WindowStyle Hidden -RedirectStandardOutput "$LogDir\redis.log" -RedirectStandardError "$LogDir\redis.err.log"
    Write-Output 'redis: starting'
}

# 3. 前端静态服务（no-cache 版，改完 css/js 刷新即生效）
if ($SkipWeb) {
    Write-Output 'web: skipped (-SkipWeb)'
} elseif (Test-PortListening $WebPort) {
    Write-Output "web: already running on $WebPort"
} elseif (-not (Get-Command python -ErrorAction SilentlyContinue)) {
    Write-Output 'web: 未找到 python，跳过静态服务'
} else {
    $serveScript = Join-Path $PSScriptRoot 'serve_nocache.py'
    $webRoot = Join-Path $RepoRoot 'myCloud-web'
    Start-Process -FilePath 'python' -ArgumentList @($serveScript, $webRoot, $WebPort) `
        -WorkingDirectory $RepoRoot -WindowStyle Hidden `
        -RedirectStandardOutput "$LogDir\web.log" -RedirectStandardError "$LogDir\web.err.log"
    Write-Output "web: starting (http://127.0.0.1:$WebPort)"
}

# 4. 8 个业务服务
$services = @('user', 'message', 'note', 'diary', 'todo', 'album', 'file', 'song', 'search')
foreach ($s in $services) {
    Start-Process -FilePath $mvn -ArgumentList @('-B', '-f', (Join-Path $RepoRoot "myCloud-$s-service\pom.xml"), 'spring-boot:run') `
        -WorkingDirectory $RepoRoot -WindowStyle Hidden `
        -RedirectStandardOutput "$LogDir\$s.log" -RedirectStandardError "$LogDir\$s.err.log"
    Write-Output "${s}: starting"
    Start-Sleep -Milliseconds 300
}

# 5. 网关（末尾启动：等业务服务先注册/就绪）
Start-Process -FilePath $mvn -ArgumentList @('-B', '-f', (Join-Path $RepoRoot 'myCloud-gateway-service\pom.xml'), 'spring-boot:run') `
    -WorkingDirectory $RepoRoot -WindowStyle Hidden `
    -RedirectStandardOutput "$LogDir\gateway.log" -RedirectStandardError "$LogDir\gateway.err.log"
Write-Output 'gateway: starting'

Write-Output ''
Write-Output 'DONE：启动约需 40-60 秒，之后执行自检：'
Write-Output '  powershell -File scripts\health.ps1'
Write-Output '健康探针：http://127.0.0.1:8080..8088/actuator/health'
Write-Output '接口文档：http://127.0.0.1:8081..8088/swagger-ui/index.html'
