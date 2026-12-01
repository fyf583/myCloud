# myCloud · Nacos 启用与排障手册

> 目标：Nacos 跑在虚拟机（VMware NAT）里，Windows 上的 8 个服务注册到它，网关用 `lb://服务名` 转发。
>
> **2026-11-30 已打通并启用**：VM `192.168.177.128`（CentOS 7.9 x86_64 / Docker 26.1.4 / Nacos 2.2.3 容器 `nacos`，已映射 8848+9848），
> 9 个服务（8 业务 + 网关）均已注册且 healthy，网关 `lb://` 正常，前端接口 200。
>
> 当时“打不开”的真实原因：**VM 的 `net.ipv4.ip_forward = 0`**。
> 典型症状：VM 内 `curl http://192.168.177.128:8848/nacos/` 返回 200，但 Windows 访问 8848 超时；
> 因为 VM 本机访问走 OUTPUT 链（不需要转发），外部流量经 PREROUTING DNAT 到 docker0 时被丢弃。

## 0. 拓扑

```
Windows (宿主机)                          VMware NAT
┌──────────────────────────────┐        ┌──────────────────────────┐
│ 8 个服务 :8081-8088  ────────┼───────▶│ Nacos 2.x :8848 (HTTP)   │
│ 网关 :8080 (lb://)   ────────┼───────▶│           :9848 (gRPC)   │
│ MySQL / Redis / web :5500    │        │           :9849 (raft)    │
└──────────────────────────────┘        └──────────────────────────┘
```

- 服务是由 Windows 主动连 Nacos，Nacos 不需要反向访问 Windows
- **9848 必须放行**（Nacos 2.x 客户端走 gRPC = 8848 + 1000），只开 8848 会出现「控制台能开、服务注册/发现超时」
- 独立部署（standalone）用不到 9849；容器只映射了 8848/9848 也没问题

### 0.1 本次修复记录（VM 内，已执行）

```bash
# 1) 打开转发（关键）
sysctl -w net.ipv4.ip_forward=1
sed -i 's/^net\.ipv4\.ip_forward.*/net.ipv4.ip_forward = 1/' /etc/sysctl.conf  # 没有则 echo 追加
sysctl -p

# 2) Nacos 容器开机自启
docker update --restart unless-stopped nacos
```

验证：

```bash
sysctl net.ipv4.ip_forward                  # 期望 = 1
ss -lntp | grep -E ':8848|:9848'            # docker-proxy 监听
```

Windows 侧再验证：

```powershell
Test-NetConnection 192.168.177.128 -Port 8848   # 期望 True
Test-NetConnection 192.168.177.128 -Port 9848   # 期望 True
Invoke-RestMethod 'http://192.168.177.128:8848/nacos/v1/console/health/readiness'   # OK
```

> 若以后又出现「VM 内 curl 200、Windows 超时」，先看 `sysctl net.ipv4.ip_forward` 是否又被改回 0；
> 另外 `iptables -P FORWARD DROP` 是 Docker 的默认策略，只要 docker0 的 ACCEPT 规则在、转发开着就正常。

## 1. 在虚拟机里启动 Nacos

### 方案 A：Docker（推荐）

把仓库里的 `scripts/nacos-vm-setup.sh` 拷进 VM，然后：

```bash
bash nacos-vm-setup.sh
# 或指定镜像/端口
NACOS_IMAGE=nacos/nacos-server:v2.4.3 bash nacos-vm-setup.sh
```

脚本会做：环境/镜像/架构检查 → 清理旧容器 → `MODE=standalone` 启动 → 等健康检查 → 打印最近日志 → 尝试放行 ufw/firewalld。

手动等价命令（镜像已下好时）：

```bash
sudo docker rm -f nacos 2>/dev/null
sudo docker run -d --name nacos \
  -e MODE=standalone \
  -e NACOS_AUTH_ENABLE=false \
  -e JVM_XMS=256m -e JVM_XMX=512m -e JVM_XMN=128m \
  -p 8848:8848 -p 9848:9848 -p 9849:9849 \
  --restart unless-stopped \
  nacos/nacos-server:v2.3.2
sudo docker logs --tail 80 nacos
```

### 方案 B：不用 Docker（zip 直跑）

```bash
# 需要 JDK 8 或 11（Nacos 2.x 不建议 JDK 17+）
cd /opt
sudo curl -LO https://github.com/alibaba/nacos/releases/download/2.3.2/nacos-server-2.3.2.tar.gz
sudo tar -zxvf nacos-server-2.3.2.tar.gz -C /opt
cd /opt/nacos/bin
sudo bash startup.sh -m standalone
sudo tail -f /opt/nacos/logs/start.out
```

## 2. 验证（先 VM 内、再 Windows）

VM 内：

```bash
curl -i http://127.0.0.1:8848/nacos/v1/console/health/readiness   # 期望 200
ss -lntp | grep -E ':8848|:9848|:9849'
```

Windows（PowerShell）：

```powershell
Test-NetConnection 192.168.177.128 -Port 8848
Test-NetConnection 192.168.177.128 -Port 9848
Start-Process 'http://192.168.177.128:8848/nacos'   # 默认 nacos / nacos
```

## 3. Windows 侧一键启用

```powershell
# 先停掉旧的 8 个服务 + 网关（只杀 8080-8088）
foreach ($p in 8080..8088) {
  $c = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue
  if ($c) { Stop-Process -Id $c.OwningProcess -Force }
}

# 启动（脚本会先检查 8848/9848 是否可达，不可达直接报错退出）
powershell -File scripts\start-all.ps1 -Nacos -NacosAddr 192.168.177.128:8848
```

发生的变化：

| 项 | 本地直连（默认） | Nacos 模式（`-Nacos`） |
|---|---|---|
| 各服务 | `spring.cloud.nacos.discovery.enabled=false` | `NACOS_ENABLED=true` + `NACOS_ADDR=VM:8848`，启动时注册 |
| 网关路由 | `http://localhost:8081..8088` | `application-nacos.yml` 把 `mycloud.route.*` 覆盖成 `lb://mycloud-xxx-service` |
| 额外依赖 | - | 网关新增 `spring-cloud-starter-loadbalancer`（`lb://` 必需） |
| 配置来源 | `application.yaml` | 同上 + profile `nacos` |

关键文件：

- `myCloud-*/src/main/resources/application.yaml`：
  `server-addr: ${NACOS_ADDR:localhost:8848}`、`enabled: ${NACOS_ENABLED:false}`
- `myCloud-gateway-service/src/main/resources/application-nacos.yml`：`discovery.enabled=true` + 8 条 `mycloud.route.*: lb://...`

关闭 Nacos：不加 `-Nacos` 重新执行 `scripts/start-all.ps1` 即可（会清掉相关环境变量）。

## 4. 验证服务是否真正注册

浏览器打开 `http://192.168.177.128:8848/nacos` → 服务管理 → 服务列表，应看到：

```
mycloud-user-service / mycloud-message-service / mycloud-note-service / mycloud-diary-service
mycloud-album-service / mycloud-todo-service / mycloud-file-service / mycloud-song-service
mycloud-gateway-service
```

命令行（PowerShell）：

```powershell
Invoke-RestMethod 'http://192.168.177.128:8848/nacos/v1/ns/service/list?pageNo=1&pageSize=50' | ConvertTo-Json -Depth 4
```

再打开前端 `http://127.0.0.1:5500` 登录，各模块能正常读写即说明网关 `lb://` 生效。

### 4.1 本次实测结果（2026-11-30 21:40）

```
services=9
mycloud-song-service / mycloud-note-service / mycloud-diary-service / mycloud-todo-service
mycloud-gateway-service / mycloud-album-service / mycloud-user-service
mycloud-message-service / mycloud-file-service

mycloud-user-service  => 192.168.23.1:8081 healthy=True enabled=True
mycloud-todo-service  => 192.168.23.1:8085 healthy=True enabled=True
mycloud-gateway-service => 192.168.23.1:8080 healthy=True enabled=True

GET /todo?pageSize=2 / GET /message?pageSize=1 / GET /user/me / GET /note?pageSize=1
=> code=200（经 8080 网关，走 lb://）
```

说明：

- 注册 IP 是 **192.168.23.1（Windows 的 VMnet1 网卡）**，因为服务都跑在 Windows 上，网关同机访问没问题；
  想指定成无线网卡可加 `-Dspring.cloud.nacos.discovery.ip=192.168.4.19`（或任何 Windows 上稳定可达的地址）
- 启动时日志里可能有一条 `Send request fail, request = InstanceRequest...` 的 **ERROR**，紧跟着就是
  `Success to connect a server` + `nacos registry, DEFAULT_GROUP ...`，属于首次 gRPC 建连与注册的竞态，注册成功后无影响
- 容器 `nacos` 已设 `--restart unless-stopped`，VM 重启后会自动拉起

## 5. 常见失败原因（按概率排序）

| 现象 | 原因 / 解决 |
|---|---|
| **VM 内 `curl` 自己的 IP 返回 200，Windows 访问超时** | **`net.ipv4.ip_forward=0`**：`sysctl -w net.ipv4.ip_forward=1` 并写入 `/etc/sysctl.conf` |
| 容器秒退，`logs` 里 `No DataSource set` | 没加 `-e MODE=standalone` |
| `logs` 里 `java.lang.OutOfMemoryError` / 容器反复重启 | VM 内存不足；给 Nacos `JVM_XMX=512m`，或把 VM 内存加到 4G |
| `exec format error` / `no matching manifest` | 镜像架构和 `uname -m` 不一致；换对应架构镜像或加 `--platform linux/amd64` |
| `port is already allocated` | 8848 被占用：`ss -lntp \| grep 8848`，`docker rm -f nacos` 后重启 |
| VM 内 `curl` 通、Windows 不通 | 防火墙：`sudo ufw allow 8848/tcp`、`9848/tcp`、`9849/tcp`；firewalld 同理 |
| Windows 8848 通、9848 不通 | 只映射了 8848；必须 `-p 9848:9848`（Nacos 2.x gRPC） |
| 控制台能开，服务注册报 `Client not connected` / 超时 | 同上：9848 没放行/没映射 |
| 控制台要求登录 | Nacos 2.4+/3.x 可能默认开鉴权，账号 `nacos/nacos`；脚本里已设 `NACOS_AUTH_ENABLE=false` |
| 服务注册的 IP 很奇怪（如 192.168.23.1） | Windows 多网卡，客户端选了 VMnet；可在启动参数加 `-Dspring.cloud.nacos.discovery.ip=192.168.4.19` |
| 网关报 `Unable to find instance for mycloud-xxx-service` | 服务没注册成功 / 9848 不通 / 改完配置没重启服务 |

## 6. 备注

- VM IP 是 VMware NAT 动态分配的（当前 `192.168.177.128`），重启 VM 可能变化；建议在 VMware 里给这台机固定 DHCP 绑定，或改用桥接
- Nacos 数据默认在容器内 `/home/nacos/data`，删容器会丢注册数据（注册信息会重新上报，不影响业务）；要持久化可加 `-v nacos_data:/home/nacos/data`
- 端口自定义时 gRPC 端口必须是 HTTP 端口 + 1000，例如 `-p 8858:8848 -p 9858:9848`
