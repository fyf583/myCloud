# myCloud · 配置中心与基础设施

本文覆盖 S4：把 9 份重复配置收敛到一处、用 Nacos 做在线覆盖、把 MySQL/Redis/Nacos 用 Compose 固化。

## 1. 配置分层

| 优先级（高 → 低） | 来源 | 位置 |
|---|---|---|
| 1 | **Nacos 配置中心** | DataId `mycloud-common.yaml`，Group `MYCLOUD` |
| 2 | 环境变量 / 启动参数 | `MYSQL_PASSWORD`、`MYCLOUD_JWT_SECRET`、`NACOS_ADDR` 等 |
| 3 | **classpath 共享默认值** | `myCloud-common/src/main/resources/mycloud-defaults.yaml` |
| 4 | 代码内置默认值 | `JwtUtil.DEFAULT_SECRET` 等 |

- 9 个服务的 `application.yaml` 现在只剩「端口 / 服务名 / multipart 上限 / 服务私有路径」，
  共享项统一由第 3 层提供：`spring.config.import=optional:classpath:mycloud-defaults.yaml`
- Nacos 模式下 `scripts/start-all.ps1 -Nacos` 会设置
  `SPRING_CONFIG_IMPORT=optional:classpath:mycloud-defaults.yaml,optional:nacos:mycloud-common.yaml?group=MYCLOUD`，
  后加载的 Nacos 配置优先级更高（这就是「线上改配置不用改仓库」的原因）

## 2. 推送 / 查看 Nacos 配置

```powershell
# 1) 首次或改完 infra/nacos/mycloud-common.yaml 后推送（保留 ${MYSQL_PASSWORD:...} 占位符）
powershell -File scripts\nacos-push-config.ps1 -NacosAddr 192.168.177.128:8848

# 2) 只看远端当前内容
powershell -File scripts\nacos-push-config.ps1 -NacosAddr 192.168.177.128:8848 -Get

# 3) 预演（不写入）
powershell -File scripts\nacos-push-config.ps1 -NacosAddr 192.168.177.128:8848 -DryRun
```

Nacos 控制台：<http://192.168.177.128:8848/nacos> → 配置管理 → 配置列表 → Group `MYCLOUD`。

> 推送脚本会先探测 `/nacos/v1/console/health/readiness`，Nacos 没起来会直接报错；
> 配置内容用 `curl --data-urlencode` 提交，避免中文被表单编码搞坏。

## 3. 生效方式

- **重启服务**：本项目没有暴露 `/actuator/refresh`，改完 Nacos 配置后重启对应服务（或 `scripts/start-all.ps1 -Nacos` 全量重启）
- **启动顺序**：先推配置 → 再 `start-all.ps1 -Nacos`（没推过配置也能启动，会退化为 classpath 默认值）

## 4. MySQL 密码轮换 runbook

> 仓库与 Nacos 里都**不再保存密码明文**：密码只在本机 `secrets/local.env`（已 gitignore）
> 或环境变量 `MYSQL_PASSWORD` 中，`scripts/start-all.ps1` 启动时自动读取并注入子进程。

```powershell
# 1) 改本机 MySQL 密码（只影响 Windows 上的 MySQL80；VM 里的 mysql8 容器与本项目无关）
mysql -uroot -p -e "ALTER USER 'root'@'localhost' IDENTIFIED BY '新密码'; FLUSH PRIVILEGES;"

# 2) 把新密码写进本机密钥文件（不入库）：secrets/local.env 内容为 MYSQL_PASSWORD=新密码
notepad secrets\local.env

# 3) 重启（改密码后旧连接池全部失效，必须重启）
powershell -File scripts\start-all.ps1            # 日志第一行会打印 mysql: password from secrets/local.env
powershell -File scripts\health.ps1

# 4) 同步更新 IDEA / Navicat / Workbench 里 root@localhost 的密码；
#    若以后用 infra/docker-compose.yml，记得在 infra/.env 里填 MYSQL_ROOT_PASSWORD
```

- 不想用 secrets 文件：`powershell -File scripts\start-all.ps1 -MysqlPassword '新密码'`
- 多机共享：把密码以明文推进 Nacos（`scripts\nacos-push-config.ps1 -MysqlPassword '新密码'`），
  仓库与 classpath 里仍保持 `${MYSQL_PASSWORD:}` 占位符
- `!`、`$`、引号等字符在 PowerShell 里建议用单引号包裹；`secrets/local.env` 是逐行文本读取，不做任何求值

## 5. Docker Compose 固化基础设施

`infra/docker-compose.yml` 提供 MySQL 8 + Redis 7 + Nacos 2.2.3：

```powershell
cd infra
copy .env.example .env     # 改 MYSQL_ROOT_PASSWORD
docker compose up -d
docker compose ps
docker compose down        # 数据保留在 volumes
```

- 首次启动 MySQL 会自动执行 `../sql/my_cloud.sql`（建库 + 建表）
- 端口冲突：Windows 本机已装 MySQL/Redis 时，先停本地服务，或改 `.env` 里的 `MYSQL_PORT`/`REDIS_PORT`
- 当前开发环境仍是「Windows MySQL + Windows Redis + VM Nacos」，Compose 是可选的替代方案
- 只校验语法不启动：`docker compose --env-file .env.example config -q`

## 6. 排障

| 现象 | 原因 / 解决 |
|---|---|
| 启动日志里有 `nacos` 相关 WARN，但服务正常 | `optional:` 前缀，Nacos 不可达时回退到 classpath 默认值，不影响启动 |
| 改了 Nacos 配置没生效 | 没重启服务；或 `SPRING_CONFIG_IMPORT` 没设置（不是用 `-Nacos` 启动的） |
| 启动报 `Failed to configure a DataSource` | 既没 Nacos 配置也没 classpath 默认值，检查 `myCloud-common` 是否已 `mvn install` |
| 推送返回 `false` | Nacos 开了鉴权（`NACOS_AUTH_ENABLE=true`），需要 accessToken；本项目默认关闭 |
| Compose 起 MySQL 后连不上 | 容器还没 ready：`docker compose logs mysql`，等 healthcheck 变 healthy |
