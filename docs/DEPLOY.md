# 部署：按需 SSH 隧道（面试 / 自己看）

> 适用场景：**本机开热点时才可访问**，不开就显示「服务暂时离线」。
> 零额外软件（Windows 自带 OpenSSH），不注册开机自启。

## 架构

```
面试官 / 你自己
   ↓  http://8.159.153.172/   或   http://8.159.153.172:8080/
┌──────────────────────────────┐
│ 阿里云 2C2G（常开，占用 ~10MB）│
│ Nginx :80 / :8080            │
│   /      → 127.0.0.1:15500   │  （SSH 反向隧道出口）
│   /api/  → 127.0.0.1:18080   │
└──────────────────────────────┘
   ↑ SSH 反向隧道（加密，本机主动连出，不需要公网 IP）
┌──────────────────────────────┐
│ 你的本机（开热点时才在线）      │
│ ssh -R 15500:127.0.0.1:5500  │
│ ssh -R 18080:127.0.0.1:8080  │
│ 10 个服务 + ES（全功能）       │
└──────────────────────────────┘
```

**为什么用 SSH 而不是 frp**：Windows 自带 `ssh.exe`，零下载；frp 客户端约 12MB，国内下载被限速到 4KB/s。

## 一、服务器一次性配置

在阿里云上以 root 执行（会装 Nginx、加本机公钥、写反代配置并启动）：

```bash
set -e

# 1) 装 Nginx
command -v nginx >/dev/null 2>&1 || dnf install -y nginx
nginx -v

# 2) 加入本机 SSH 公钥（免密，只允许这一把钥匙）
mkdir -p /root/.ssh && chmod 700 /root/.ssh
touch /root/.ssh/authorized_keys && chmod 600 /root/.ssh/authorized_keys
grep -q 'mycloud-aliyun' /root/.ssh/authorized_keys || \
  echo 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAINk+LPBc5+69acp4+26CIpAiKg6EGnKkpjPhCauIUV+3 mycloud-aliyun' >> /root/.ssh/authorized_keys
echo "公钥已就绪"

# 3) 离线页（本机没开隧道时显示）
cat > /usr/share/nginx/html/offline.html <<'HTML'
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>myCloud · 暂时离线</title>
<style>
  body{margin:0;height:100vh;display:flex;align-items:center;justify-content:center;
       font-family:-apple-system,"Segoe UI","Microsoft YaHei",sans-serif;background:#f8fafc;color:#334155}
  .box{text-align:center;padding:40px}
  .emoji{font-size:56px}
  h1{font-size:20px;margin:16px 0 8px}
  p{color:#64748b;font-size:14px;margin:4px 0}
</style>
</head>
<body>
<div class="box">
  <div class="emoji">😴</div>
  <h1>myCloud 暂时离线</h1>
  <p>站长还没有开启服务，请稍后再试。</p>
</div>
</body>
</html>
HTML

# 4) 去掉 nginx.conf 自带的 default server
#    实测 alinux3 的 nginx 1.24.0 自带 `server { listen 80; server_name _; }`，
#    它会和我们的站点抢 80（nginx -t 会报 conflicting server name "_"），
#    表现为 http://IP/ 打开的是默认页/404 而不是前端。
[ -f /etc/nginx/nginx.conf ] && cp -n /etc/nginx/nginx.conf /etc/nginx/nginx.conf.bak
cat > /etc/nginx/nginx.conf <<'NGINXCONF'
user nginx;
worker_processes auto;
error_log /var/log/nginx/error.log notice;
pid /run/nginx.pid;
include /usr/share/nginx/modules/*.conf;

events {
    worker_connections 1024;
}

http {
    log_format main '$remote_addr - $remote_user [$time_local] "$request" '
                    '$status $body_bytes_sent "$http_referer" '
                    '"$http_user_agent" "$http_x_forwarded_for"';
    access_log /var/log/nginx/access.log main;

    sendfile on;
    tcp_nopush on;
    keepalive_timeout 65;
    types_hash_max_size 4096;

    include /etc/nginx/mime.types;
    default_type application/octet-stream;

    include /etc/nginx/conf.d/*.conf;
}
NGINXCONF

# 5) Nginx 站点：同时监听 80 和 8080，前端走 /，接口走 /api/
[ -f /etc/nginx/conf.d/default.conf ] && mv /etc/nginx/conf.d/default.conf /etc/nginx/conf.d/default.conf.bak
cat > /etc/nginx/conf.d/mycloud.conf <<'NGINX'
server {
    listen 80 default_server;
    listen 8080 default_server;
    server_name _;

    client_max_body_size 50m;

    # 前端页面（来自本机 5500，经 SSH 隧道 15500）
    location / {
        proxy_pass http://127.0.0.1:15500;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_read_timeout 120s;

        # 隧道没起时显示离线页；=200 让浏览器正常渲染而不是停在 502 错误页
        error_page 502 503 504 =200 /offline.html;
    }

    # 网关接口（来自本机 8080，经 SSH 隧道 18080）
    # 这里刻意不写 error_page：保持真实 502/503，前端 XHR 才能正确提示
    location /api/ {
        proxy_pass http://127.0.0.1:18080/;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_read_timeout 120s;
        proxy_send_timeout 120s;
    }

    location = /offline.html {
        root /usr/share/nginx/html;
        internal;
    }
}
NGINX

# 6) 校验并启动
nginx -t
systemctl enable --now nginx
systemctl reload nginx
ss -lntp | grep -E ':80 |:8080 ' || echo "警告：80/8080 没有监听"
echo "服务器配置完成"
```

**阿里云安全组**只需放行：

| 端口 | 用途 |
|---|---|
| `80` | 访问入口（不带端口） |
| `8080` | 访问入口（备用；若 80 被未备案策略拦截就用这个） |
| `22` | SSH（建议限制来源为本机 IP，不固定就保持 0.0.0.0/0） |

> 不需要开 15500 / 18080：SSH 隧道只在服务器本地监听，由 Nginx 反代。

## 二、每次使用（本机）

```powershell
cd D:\myProject\myCloud\myCloud

# 1. 手机开热点，本机连上
# 2. 启动服务（如果没在跑）
powershell -File scripts\start-all.ps1

# 3. 建立隧道（前台窗口，关掉即断开）
powershell -File scripts\start-tunnel.ps1
```

脚本会先检查 8080/5500 是否在监听、服务器 22 是否可达，然后打印：

```
访问地址：http://8.159.153.172/  或  http://8.159.153.172:8080/
关闭此窗口即断开隧道
```

## 三、验证

```powershell
# 本机（应返回登录页 HTML）
curl.exe -s http://localhost:5500/ | Select-Object -First 1

# 服务器（Nginx 是否在监听 80/8080）
ssh -i $env:USERPROFILE\.ssh\mycloud_aliyun root@8.159.153.172 "ss -lntp | grep -E ':80 |:8080 '"

# 服务器（隧道建立后：15500 → 302 跳 index.html；18080 → {"status":"UP"}）
ssh -i $env:USERPROFILE\.ssh\mycloud_aliyun root@8.159.153.172 "curl -s -o /dev/null -w 'front=%{http_code}\n' http://127.0.0.1:15500/; curl -s http://127.0.0.1:18080/actuator/health"

# 服务器（隧道没起时：页面 200 + 离线页 704 字节，API 仍 502）
ssh -i $env:USERPROFILE\.ssh\mycloud_aliyun root@8.159.153.172 "curl -s -o /dev/null -w 'page=%{http_code} size=%{size_download}\n' http://127.0.0.1:8080/; curl -s -o /dev/null -w 'api=%{http_code}\n' http://127.0.0.1:8080/api/user/me"

# 公网（用手机 4G，不要连 WiFi）
#   http://8.159.153.172/       → 能打开 = 80 可用（安全组必须放行 80）
#   http://8.159.153.172:8080/  → 一定能打开（实测 200，标题「登录 · myCloud」）
```

## 四、排障

| 现象 | 原因 | 解决 |
|---|---|---|
| 打开显示「myCloud 暂时离线」 | 本机没开隧道 / 隧道断了 | 本机重跑 `start-tunnel.ps1` |
| `start-tunnel.ps1` 报「8080 端口没有监听」 | 服务没起 | `start-all.ps1` |
| 隧道启动报 `remote port forwarding failed` | 服务器 15500/18080 被占（上次隧道没断干净） | 服务器执行 `ss -lntp \| grep -E '15500\|18080'`，杀掉残留 ssh 进程 |
| 页面能打开但登录报网络错误 | `/api` 反代没生效 | 服务器检查 `nginx -t` 和 `/etc/nginx/conf.d/mycloud.conf` |
| 页面能打开，但登录/注册一点就失败，F12 里 **POST 全是 403、响应体 0 字节**（GET 正常） | 网关 CORS 白名单里没有线上 Origin（浏览器对同源 POST 也会带 `Origin`） | 网关 `spring.cloud.gateway.globalcors` 的 `allowed-origins` 加入线上地址（本仓库已默认含 `http://8.159.153.172` / `:8080`），或用环境变量 `MYCLOUD_CORS_ORIGINS` 覆盖后重启网关 |
| 上传文件 413 | Nginx `client_max_body_size` 太小 | 已设 50m，够用 |
| 手机连 WiFi 打不开 | 手机和本机在同一局域网，DNS/端口不同 | 面试时用 4G 验证 |
| 80 打不开、8080 能打开 | 安全组没放行 80（连接超时），或阿里云对未备案 IP 的 80 做了拦截 | 放行 80/TCP；不确定就直接发 8080 地址 |
| `http://IP:8080/` 是 Nginx 默认页或 404 | `nginx.conf` 自带的 `server { listen 80; server_name _; }` 抢了 80 | 用第一节的精简 `nginx.conf`；`nginx -t` 不应再出现 `conflicting server name "_"` |
| 隧道没起时页面停在 502，看不到离线页 | `error_page` 少了 `=200`，或写在了 `/api/` 的 location 里 | 按第一节写在 `location /` 内：`error_page 502 503 504 =200 /offline.html;` |
| `ssh` 报 `Permission denied (publickey)` | 服务器 `authorized_keys` 里没有本机公钥 | 控制台执行第一节第 2 步；`wc -l /root/.ssh/authorized_keys` 应为 1 |
| 端口「连接超时」而不是「积极拒绝」 | 安全组没放行（丢包）；「积极拒绝」才是已放行但没进程监听 | 前者改安全组，后者查 `ss -lntp` 和 `systemctl status nginx` |

## 五、面试前 Checklist（提前 10 分钟）

- [ ] 手机开热点，电脑连上
- [ ] `powershell -File scripts\start-all.ps1`，等 `health.ps1` 输出 `ALL OK`
- [ ] `powershell -File scripts\start-tunnel.ps1`，看到「访问地址」
- [ ] **手机关 WiFi、用 4G** 打开 `http://8.159.153.172:8080/`，能登录
- [ ] 搜一次「分页」，确认搜索能用
- [ ] 把地址发给面试官（优先给不带端口的 80，打不开再给 8080）
- [ ] 演示期间**别关热点、别关隧道窗口、别让电脑睡眠**

## 六、安全说明

| 项 | 现状 |
|---|---|
| 隧道 | SSH 加密；只有一把密钥能登录；`authorized_keys` 里只加了本机这一把 |
| 端口暴露 | 只有 80/8080 对外（Nginx）；网关 8080 只监听本机，由 Nginx 反代 |
| 数据库 | 服务器上的 MariaDB 监听 0.0.0.0:3306，**安全组不要放行 3306** |
| JWT 密钥 | 本机继续用默认密钥（仅内网/隧道使用）。如果要长期公开，必须配 `MYCLOUD_JWT_SECRET` |
| 关闭隧道 | 关闭 `start-tunnel.ps1` 窗口即可；服务器上残留的 ssh 会话会在 30 秒心跳失败后自动断开 |

## 七、实测环境与预检（2026-12-04）

本仓库这套配置实际在下面这台机器上跑通，可直接对照：

| 项 | 实测值 | 结论 |
|---|---|---|
| 系统 | Alibaba Cloud Linux 3 (OpenAnolis Edition) | `dnf` 源含 `alinux3-os/updates/plus/epel` |
| Nginx | `1.24.0-3.0.2.al8.9`（`alinux3-updates`） | 可直接 `dnf install -y nginx` |
| SELinux | **Disabled** | ✅ 不需要 `setsebool` |
| firewalld | **inactive** | ✅ 不需要额外放行（全靠安全组） |
| 内存 / 磁盘 | 1870M / 40G（用 5.4G） | 只跑 Nginx 够用 |
| 公网 | `:8080` → **200**（标题「登录 · myCloud」）；`:80` → 超时（安全组未放行） | 面试给 8080 即可 |

**上服务器后先跑这段只读预检**（任何一步和上表不一样，再按提示处理）：

```bash
echo "=== OS ===";        head -2 /etc/os-release
echo "=== SELinux ===";   getenforce
echo "=== firewalld ==="; systemctl is-active firewalld
echo "=== nginx ===";     (nginx -v 2>&1) || echo "NOT INSTALLED"
echo "=== listen ===";    ss -lntp | grep -E ':80 |:8080 |:15500 |:18080 ' || echo "NO_LISTENER"
echo "=== mem/disk ===";  free -m | head -2; df -h / | tail -1
```

如果你的镜像和上表不同（CentOS/RHEL 常见）：

```bash
# SELinux = Enforcing 时，Nginx 反代 127.0.0.1 会被拒绝（表现为 502）
setsebool -P httpd_can_network_connect 1

# firewalld = active 时，安全组放了 80 也进不来
firewall-cmd --permanent --add-service=http
firewall-cmd --permanent --add-port=8080/tcp
firewall-cmd --reload
```

## 八、权限与封号

### 角色

| 角色 | 能做什么 |
|---|---|
| 游客（未登录） | 浏览全部内容 |
| 任意登录用户 | + 发留言 + 下载文件 |
| 站长（`MYCLOUD_OWNER_USER_ID`，默认 1） | 全部写操作、公告、搜索运维 |

网关 `AuthGlobalFilter` 的规则（精确匹配，不能用前缀）：

```text
公开      /auth/login /auth/register /auth/captcha、/album/file/**、GET /actuator/health
游客可读  其余所有 GET（除 /user/**、/file/download/**、/search/admin**）
登录可写  POST /message（精确）、GET /file/download/**、/auth/logout、GET /user/**
站长      其余所有 POST（增删改、上传、公告、/search/admin**、/user/ban/**）
```

> 注意：`POST /message/{id}`（删留言）和 `POST /message/notice`（改公告）**必须**是站长权限，
> 规则写成 `startsWith("/message")` 会把它们一起放行。

### 封号 / 解封

推荐用接口（站长登录后带 token，经 Nginx）：

```bash
curl -X POST -H "token: <你的 token>" http://8.159.153.172:8080/api/user/ban/2
curl -X POST -H "token: <你的 token>" http://8.159.153.172:8080/api/user/unban/2
```

接口会同时做两件事：`status = 2` + `DEL login:token:2`，**已登录的 token 立刻失效**。

直接改库也行，但**必须手动删会话**，否则 token 在过期前仍然有效：

```sql
UPDATE my_cloud.user SET status = 2 WHERE id = 2;
```

```bash
redis-cli DEL login:token:2
```

> 登录 SQL 自带 `status = 1`，所以封号后这个号再也登不进来。

### 查「留言是谁发的」

```sql
SELECT m.id, m.message, m.user_id, u.username, m.create_time
FROM message m LEFT JOIN user u ON u.id = m.user_id
ORDER BY m.create_time DESC;
```

`user_id` 为 NULL 的是游客留言（游客没有账号，只能靠 IP 层限流）。

### 已加固项（本机 / 服务器）

- JWT 密钥：`secrets/local.env` 里的 `MYCLOUD_JWT_SECRET`（不再使用源码里的默认值；**改密钥会让所有 token 失效，需要重新登录**）
- SSH：`PasswordAuthentication no` + `PermitRootLogin prohibit-password`（只允许密钥登录）
- Nginx：`server_tokens off`
- 登录失败计数按「IP + 用户名」，别人试错不会锁住站长账号

## 九、SSH 登录方式

服务器已关闭密码登录（`PasswordAuthentication no`、`PermitRootLogin prohibit-password`），只能走密钥。

### 两把密钥的分工

| 密钥 | 用途 | 格式 |
|---|---|---|
| `~/.ssh/mycloud_aliyun` | 命令行 / 脚本 | OpenSSH（ed25519） |
| `~/.ssh/mycloud_aliyun_rsa` | FinalShell / JetBrains / IDEA 等 Java 客户端 | **PEM**（RSA 4096） |

为什么需要第二把：FinalShell 这类客户端底层是 **JSch**，既不支持 **ed25519**，
也不认 `-----BEGIN OPENSSH PRIVATE KEY-----` 这种新格式，所以专门生成一把 RSA 并转成 PEM：

```bash
ssh-keygen -t rsa -b 4096 -f ~/.ssh/mycloud_aliyun_rsa -C "mycloud-aliyun-rsa"   # 生成（passphrase 留空）
ssh-keygen -p -m PEM -f ~/.ssh/mycloud_aliyun_rsa -P "" -N ""                    # 转成 PEM
```

把公钥追加到服务器：

```powershell
type "$env:USERPROFILE\.ssh\mycloud_aliyun_rsa.pub" |
  ssh -i "$env:USERPROFILE\.ssh\mycloud_aliyun" root@8.159.153.172 "cat >> /root/.ssh/authorized_keys"
```

### 命令行登录（零输入）

```powershell
ssh -i "$env:USERPROFILE\.ssh\mycloud_aliyun" root@8.159.153.172
```

### FinalShell 配置

1. 连接管理器 → 右键连接 → 编辑
2. 主机 `8.159.153.172`、端口 `22`、用户名 `root`
3. 认证方法选「**公钥**」→ 私钥选 `C:\Users\<你>\.ssh\mycloud_aliyun_rsa`（**不要选 `.pub`**）
4. 私钥密码留空（生成时没有设 passphrase）

### 恢复密码登录

```bash
cp /etc/ssh/sshd_config.bak2 /etc/ssh/sshd_config
sshd -t && systemctl reload sshd
```

### 换设备 / 丢钥匙

- 把私钥文件拷过去（注意保管），或
- 新设备 `ssh-keygen -t ed25519 -f ~/.ssh/xxx` 后，把 `xxx.pub` 追加到 `/root/.ssh/authorized_keys`

> ⚠️ 密码登录已关闭：私钥丢了只能用阿里云控制台的「远程连接 / Workbench」（不走 SSH 密码）进去重新配置。
> 建议把两把私钥备份到 U 盘或密码管理器。

