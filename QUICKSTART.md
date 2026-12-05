# 快速上手（Cheat Sheet）

> 每天开机后照着这个跑。完整部署 / 运维见 [docs/DEPLOY.md](docs/DEPLOY.md)，项目说明见 [README.md](README.md)。

## 1. 启动（本机使用）

```powershell
cd D:\myProject\myCloud\myCloud
powershell -File scripts\start-all.ps1
```

等 **40~60 秒**，然后自检：

```powershell
powershell -File scripts\health.ps1
```

最后一行输出 `ALL OK` 就说明 10 个服务 + 前端都起来了。

## 2. 打开地址

| 场景 | 地址 |
|---|---|
| 本机（默认进首页，不登录也能看） | http://127.0.0.1:5500/ |
| 本机登录页 | http://127.0.0.1:5500/index.html |
| 公网（需先开隧道） | http://8.159.153.172:8080/ |

> 打开 `/` 会直接进首页（游客模式），想登录就点右上角「登录」。

## 3. 公网访问（可选，给别人 / 手机 4G 看）

```powershell
powershell -File scripts\start-tunnel.ps1
```

- 会弹出一个 PowerShell 窗口，**关掉即断开**，最小化不影响
- 不开隧道时，公网地址显示「myCloud 暂时离线」

## 4. 窗口能不能关

| 窗口 | 能关吗 | 说明 |
|---|---|---|
| 跑 `start-all.ps1` 的那个 | ✅ 能 | 服务是后台进程，关终端不影响 |
| 跑 `start-tunnel.ps1` 的那个（标题含「myCloud 隧道」） | ❌ **不能** | 关了公网就断 |

## 5. 停止 / 重启

```powershell
# 只断公网：直接关隧道窗口
# 停全部服务：结束 java 进程
Get-Process java | Stop-Process -Force
# 最省事：重启电脑
```

> 改过 `myCloud-common` 后要先 install 再启动：
>
> ```powershell
> mvn -B -q -f myCloud-common\pom.xml install -Dmaven.test.skip=true
> ```

## 6. 打不开怎么办

```powershell
powershell -File scripts\health.ps1      # 先看哪个 DOWN
powershell -File scripts\start-all.ps1   # 全挂就重跑（已在跑的会自动跳过）
```

| 现象 | 处理 |
|---|---|
| 5500 打不开 | 前端没起，重跑 `start-all.ps1` |
| 页面能开但登录报错 | 网关 8080 没起，看 `logs\gateway.log` |
| 公网显示「暂时离线」 | 隧道窗口被关了，重跑 `start-tunnel.ps1` |
| 搜索返回 503 | VM（192.168.177.128）没开；开 VM 后 search 会自动恢复，无需重启 |
| 改了 CSS/JS 没生效 | 忘了 bump 版本号（见第 9 节） |
| 单个服务重启后 503 / 500 | 手动启动没加载 `secrets/local.env`（`MYSQL_PASSWORD` 为空），改用 `start-all.ps1` |

## 7. 端口速查

| 端口 | 用途 |
|---|---|
| 5500 | 前端（serve_nocache.py） |
| 8080 | 网关（JWT + 会话校验） |
| 8081 / 8082 / 8083 / 8084 | user / message / note / diary |
| 8085 / 8086 / 8087 / 8088 | todo / album / file / song |
| 8090 | search |
| 6379 | Redis |

## 8. 账号与权限

| 角色 | 能做什么 |
|---|---|
| 游客（不登录） | 浏览全部内容 |
| 任意登录用户 | + 发留言 + 下载文件 |
| 站长 `fyf_t59618` | 全部（增删改、上传、公告、封号） |

## 9. 改前端后必做

```powershell
powershell -File scripts\bump-web-version.ps1
```

版本号 +1（当前 `?v=20261204j`），否则浏览器会用缓存的旧 CSS/JS。

## 10. 服务器

```powershell
# 命令行登录（密钥，零输入）
ssh -i "$env:USERPROFILE\.ssh\mycloud_aliyun" root@8.159.153.172

# FinalShell 用另一把 RSA 密钥：~/.ssh/mycloud_aliyun_rsa（PEM 格式）
```

详见 [docs/DEPLOY.md](docs/DEPLOY.md) 第九节「SSH 登录方式」。
