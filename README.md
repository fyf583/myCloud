# myCloud

个人云空间：Spring Cloud 微服务 + 原生 HTML/CSS/JS 前端。8 个业务服务 + 1 个网关，Nacos 服务发现可选。

![CI](https://github.com/fyf583/myCloud/actions/workflows/ci.yml/badge.svg)

## 技术栈

- Spring Boot 3.2.0 / Spring Cloud 2023.0.1 / Spring Cloud Alibaba 2023.0.1.0
- MyBatis（XML mapper）+ MySQL 8 + Redis
- JWT（jjwt 0.11.5）+ Redis 会话校验，鉴权统一在网关
- springdoc-openapi 2.3.0（每个业务服务自带 Swagger UI）
- 前端：无构建工具的原生页面，由 `scripts/serve_nocache.py` 以 no-cache 方式托管

## 模块与端口

| 模块 | 端口 | 说明 |
|---|---|---|
| myCloud-gateway-service | 8080 | 统一入口、CORS、JWT + Redis 会话校验、`X-User-Id` 透传 |
| myCloud-user-service | 8081 | 登录/注册/验证码、用户资料、头像 |
| myCloud-message-service | 8082 | 留言板、顶栏公告（Redis） |
| myCloud-note-service | 8083 | 笔记与分组 |
| myCloud-diary-service | 8084 | 日记 |
| myCloud-todo-service | 8085 | 待做日程（含撤销完成） |
| myCloud-album-service | 8086 | 相册（魔数校验 + 静态图片加固） |
| myCloud-file-service | 8087 | 文件分享 |
| myCloud-song-service | 8088 | 歌单 |
| myCloud-search-service | 8090 | 搜索事件消费者（当前内存索引，待接 ES） |
| myCloud-common | - | 统一返回体、异常、JWT、Redis key、枚举、游标分页 |
| myCloud-web | 5500 | 前端页面（`?v=` 版本号约定见 `myCloud-web/README.md`） |

## 环境要求

- **JDK 17**（根 pom 与 9 个模块统一使用 17；CI 同样使用 temurin 17）
- Maven 3.9+
- MySQL 8：建库 `my_cloud`，导入 `sql/my_cloud.sql`
- Redis 7：网关与 user-service 共用（会话 `login:token:{userId}`、验证码、公告）
- Python 3.8+：仅用于托管前端静态文件
- Nacos 2.2.3（可选）：见 [docs/NACOS.md](docs/NACOS.md)

## 快速开始（本地直连模式）

```powershell
# 1. 初始化数据库（只做一次；增量脚本在 sql/migrate_*.sql）
mysql -uroot -p my_cloud < sql/my_cloud.sql

# 2. 启动 Redis / 前端 / 8 个业务服务 / 网关（日志写到 <仓库>/logs）
powershell -File scripts\start-all.ps1

# 3. 自检：9 个 /actuator/health + 前端 5500 + 网关鉴权
powershell -File scripts\health.ps1
```

浏览器打开 <http://127.0.0.1:5500>（不要用 `file://` 直接打开，网关 CORS 只放行 5500/5501）。

### Nacos 模式（服务发现 + 配置中心）

```powershell
# 1) 把共享配置推到 Nacos（数据源 / Redis / MyBatis / 日志 / JWT）
powershell -File scripts\nacos-push-config.ps1 -NacosAddr 192.168.177.128:8848

# 2) 启动：9 个服务注册到 Nacos，网关路由由 http://localhost:808x 切换为 lb://mycloud-xxx-service，
#    并通过 SPRING_CONFIG_IMPORT 叠加 Nacos 上的 mycloud-common.yaml（优先级高于 classpath 默认值）
powershell -File scripts\start-all.ps1 -Nacos -NacosAddr 192.168.177.128:8848
```

配置分层、密码轮换、Compose 固化见 [docs/CONFIG.md](docs/CONFIG.md)；Nacos 安装排障见 [docs/NACOS.md](docs/NACOS.md)。

### 搜索事件（MQ，可选）

默认关闭。在 `secrets/local.env` 里设置 `MQ_ENABLED=true` 并配好 `MQ_HOST/MQ_PORT/MQ_USER/MQ_PASS` 后，
业务写操作会向 RabbitMQ 发事件，由 `mycloud-search-service`（8090）消费：

```powershell
curl.exe "http://127.0.0.1:8090/search/debug/stats"     # {"note":N}
curl.exe "http://127.0.0.1:8090/search/debug/events"    # 最近事件
```

链路细节、事件格式、**接 Elasticsearch 的两种方案**见 [docs/SEARCH.md](docs/SEARCH.md)。

## 构建与测试

```powershell
mvn -B test                                  # 25 个纯单测，不需要 MySQL/Redis
mvn -B -DskipTests package                   # 出 9 个 jar
mvn -B -f myCloud-common/pom.xml install     # 改过 common 必须先 install，再重启服务
```

GitHub Actions（`.github/workflows/ci.yml`）在每次 push / PR 到 `main` 时执行 `mvn test` + `package`。

## 健康检查与接口文档

- 健康探针：`http://127.0.0.1:8080..8088/actuator/health`（只暴露 health，`show-details=never`）
- Swagger UI：`http://127.0.0.1:8081..8088/swagger-ui/index.html`
- OpenAPI JSON：`http://127.0.0.1:8081..8088/v3/api-docs`
- 网关是 WebFlux，仅提供 `/actuator/health`，不接入 springdoc

## 目录结构

```
.
├─ .github/workflows/ci.yml      # CI：mvn test + package
├─ docs/
│  ├─ NACOS.md                   # Nacos 安装与服务发现排障
│  ├─ CONFIG.md                  # 配置分层 / 密码轮换 / Compose
│  └─ SEARCH.md                  # 搜索事件链路（MQ）与接 ES 的两种方案
├─ infra/
│  ├─ docker-compose.yml         # MySQL 8 + Redis 7 + Nacos 2.2.3（可选）
│  ├─ .env.example               # 复制成 .env 使用
│  └─ nacos/mycloud-common.yaml  # 推送到 Nacos 的共享配置
├─ scripts/
│  ├─ start-all.ps1              # 一键启动（路径自动推导，支持 -Nacos/-LogDir/-Skip* 等）
│  ├─ health.ps1                 # 自检：9 个健康探针 + 前端 + 网关 401
│  ├─ bump-web-version.ps1       # 统一 bump 前端 ?v= 版本号（9 个 html + README）
│  ├─ nacos-push-config.ps1      # 推送/查看 Nacos 共享配置
│  ├─ serve_nocache.py           # no-cache 静态服务器
│  └─ nacos-vm-setup.sh          # 在 VM 内启动 Nacos（Docker）
├─ sql/                          # 建表脚本 + migrate_* 增量脚本
├─ myCloud-common/               # 公共模块（含 mycloud-defaults.yaml 共享配置）
├─ myCloud-*-service/            # 8 个业务服务 + 网关
└─ myCloud-web/                  # 前端页面
```

## 约定

- 统一返回体 `{code, msg, data}`；异常统一在 `GlobalExceptionHandler` 映射 HTTP 状态：
  业务异常 400、静态资源不存在 404、上传超限 413、未知异常 500（堆栈只进日志）
- 登录失败 5 次锁定 10 分钟（`login:fail:{username}`，TTL 600s）
- 列表接口统一游标分页，索引为 `(create_time, id)` 复合索引
- 改 `css/`、`js/` 后必须同步 bump 9 个 html 与 `myCloud-web/README.md` 里的 `?v=` 版本号：
  `powershell -File scripts\bump-web-version.ps1`（`-DryRun` 只看不写，`-Version 20261201a` 指定版本）
- MySQL 密码不写进仓库：放本机 `secrets/local.env`（已 gitignore）或设 `MYSQL_PASSWORD`，
  `scripts/start-all.ps1` 会自动读取；也可临时用 `-MysqlPassword '...'` 传入
- 环境变量：`NACOS_ENABLED` / `NACOS_ADDR` / `SPRING_PROFILES_ACTIVE` / `SPRING_CONFIG_IMPORT` / `MYCLOUD_JWT_SECRET` / `MYCLOUD_REDIS_EXE` / `MYSQL_PASSWORD` / `MQ_ENABLED` / `MQ_HOST` / `MQ_PORT` / `MQ_USER` / `MQ_PASS`
- 配置分层：Nacos（可选）> 环境变量 > `myCloud-common` 的 `mycloud-defaults.yaml` > 代码内置默认值，详见 [docs/CONFIG.md](docs/CONFIG.md)
- SQL 日志由 `logging.level.com.fyf.mapper` 控制（默认 debug，生产可调 info）
