# myCloud

> 日常启动、访问地址、排障速查：**[QUICKSTART.md](QUICKSTART.md)**

个人云空间：**Spring Cloud 微服务 + 原生 HTML/CSS/JS**。8 个业务服务 + 网关 + 独立搜索服务，
写笔记、记日记、传照片、管日程、分享文件、收藏歌单——**全部能一次搜到**。

[![CI](https://github.com/fyf583/myCloud/actions/workflows/ci.yml/badge.svg)](https://github.com/fyf583/myCloud/actions/workflows/ci.yml)

<p align="center">
  <img src="docs/images/home.png" width="46%" alt="首页">
  <img src="docs/images/note.png" width="46%" alt="笔记本">
</p>
<p align="center">
  <img src="docs/images/search.png" width="62%" alt="全局搜索">
</p>

## 功能

- **登录 / 注册**：图形验证码、JWT + Redis 会话、密码错误 5 次锁定 10 分钟
- **留言板**：公共留言 + 顶栏公告（存 Redis，可编辑）
- **笔记本**：分组管理、游标分页、自动加载更多
- **日记本**：卡片式时间线，默认显示 4 行、点开看全文，按月分隔 + 年月索引
- **相册**：上传前校验文件魔数（改扩展名无效）、UUID 落盘、软删除
- **待做日程**：未完成 / 已完成两栏，支持完成与撤销
- **文件分享**：上传、下载、删除
- **我的歌单**：单条添加 / 批量导入 / 编辑歌名歌手，按导入年月分组
- **全局搜索**：跨 7 个模块搜索，IK 中文分词，命中词高亮，点开看详情

## 权限

| 角色 | 能做什么 |
|---|---|
| **游客**（未登录） | 浏览全部内容：留言、笔记、日记、相册、歌单、日程、搜索 |
| **登录用户** | 上面那些 + **发留言** + **下载文件** |
| **站长**（`MYCLOUD_OWNER_USER_ID`，默认 `1`） | 全部：增删改、上传、公告、搜索运维 |

网关按「方法 + 路径」判断：查看类 `GET` 直接放行；写操作校验 `X-User-Id` 是否等于站长，
不匹配返回 403「仅站长可操作」。放行时也会先删掉客户端伪造的 `X-User-Id`，只有 token 校验通过才写入真实值。
封号（`user.status = 2`）后会同时删除 Redis 会话，已登录的 token 立即失效。

## 架构

```mermaid
flowchart LR
    B["浏览器 :5500<br/>原生 HTML/CSS/JS"] --> G["网关 :8080<br/>JWT + Redis 会话校验<br/>X-User-Id 透传"]
    G --> U["user :8081<br/>登录/资料/头像"]
    G --> M["message :8082<br/>留言/公告"]
    G --> N["note :8083<br/>笔记/分组"]
    G --> D["diary :8084"]
    G --> T["todo :8085"]
    G --> A["album :8086"]
    G --> F["file :8087"]
    G --> S["song :8088"]
    G --> SE["search :8090<br/>事件消费 + 搜索 API"]

    U --> R[("Redis<br/>会话/验证码/公告")]
    G --> R
    U & M & N & D & T & A & F & S --> DB[("MySQL<br/>my_cloud")]

    N & D & M & A & S & T -. "写操作事件（异步）" .-> MQ[("RabbitMQ")]
    MQ --> SE
    SE --> ES[("Elasticsearch 8.13<br/>+ IK 分词")]
    DB -. "启动自动回填（对账）" .-> SE
```

**搜索链路是旁路的**：业务只负责「写库 + 发一条事件」，不关心 ES；
broker 或 ES 挂掉不会影响任何写接口，搜索恢复后自动可用。

## 技术栈

| 层 | 选型 |
|---|---|
| 框架 | Spring Boot 3.2.0 / Spring Cloud 2023.0.1 / Spring Cloud Alibaba 2023.0.1.0 |
| 数据 | MySQL 8 + MyBatis（XML mapper）+ Redis 7 |
| 鉴权 | JWT（jjwt 0.11.5）+ Redis 会话双校验，统一在网关 |
| 消息 | RabbitMQ 3.8（topic exchange + 死信队列） |
| 搜索 | Elasticsearch 8.13.4 + analysis-ik 8.13.4（`ik_max_word` 写入 / `ik_smart` 查询） |
| 文档 | springdoc-openapi 2.3.0（每个业务服务自带 Swagger UI） |
| 运维 | Actuator health（含自定义 ES 探针）、GitHub Actions |
| 前端 | 原生 HTML/CSS/JS，无构建工具，`scripts/serve_nocache.py` 托管 |

## 三个值得说的点

**1. 统一鉴权，下游零代码**
网关先验 JWT 签名，再比对 Redis 里的会话（登出或换设备重新登录，旧 token 立刻失效），
解析出的 `userId` 以 `X-User-Id` 透传给下游；8 个业务服务不写一行鉴权代码。
客户端伪造的 `X-User-Id` 会被网关覆盖。

**2. 搜索旁路，不拖垮主流程**
写库成功后异步发 MQ 事件（`mycloud.mq.async=true`，单线程有界队列），
消费者写 ES。实测 **broker 完全停掉时，`POST /note` 仍只需 270ms**（同步发送时是 3s 连接超时）；
**ES 停掉时搜索返回 503 + 中文提示**，其余 7 个模块不受影响；search-service 每次启动自动回填对账，
补上事件丢失造成的不一致。

**3. 工程化闭环**
52 个 HTTP 接口 / 9 个测试类 47 个用例 / GitHub Actions（`mvn test` + `package`）/
`start-all.ps1` 一键启动 + `health.ps1` 自检 + `bump-web-version.ps1` 统一前端版本号。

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
| myCloud-search-service | 8090 | 全局搜索（ES 索引 + MQ 消费者 + 启动自动回填） |
| myCloud-common | - | 统一返回体、异常、JWT、Redis key、枚举、游标分页、搜索事件模型 |
| myCloud-web | 5500 | 前端页面（`?v=` 版本号约定见 `myCloud-web/README.md`） |

## 环境要求

| 依赖 | 必需 | 说明 |
|---|---|---|
| JDK 17 | ✅ | 根 pom 与 9 个模块统一 17，CI 同样是 temurin 17 |
| Maven 3.9+ | ✅ | |
| MySQL 8 | ✅ | 建库 `my_cloud`，导入 `sql/my_cloud.sql` |
| Redis 7 | ✅ | 会话 `login:token:{userId}`、验证码、公告 |
| Python 3.8+ | ✅ | 仅用于托管前端静态文件 |
| RabbitMQ | 可选 | 不开也能跑，只是搜索索引不随写操作更新 |
| Elasticsearch 8.13 + IK | 可选 | 不开时搜索走内存索引（重启清空） |
| Nacos 2.2.3 | 可选 | 服务发现 + 配置中心，见 [docs/NACOS.md](docs/NACOS.md) |

## 快速开始（本地直连模式）

```powershell
# 1. 初始化数据库（只做一次；增量脚本在 sql/migrate_*.sql）
mysql -uroot -p my_cloud < sql/my_cloud.sql

# 2. 启动 Redis / 前端 / 8 个业务服务 / 搜索服务 / 网关（日志写到 <仓库>/logs）
powershell -File scripts\start-all.ps1

# 3. 自检：10 个 /actuator/health + 前端 5500 + 网关鉴权
powershell -File scripts\health.ps1
```

浏览器打开 <http://127.0.0.1:5500>（不要用 `file://`，网关 CORS 只放行 5500/5501）。

### Nacos 模式（服务发现 + 配置中心）

```powershell
# 1) 把共享配置推到 Nacos（数据源 / Redis / MyBatis / 日志 / JWT）
powershell -File scripts\nacos-push-config.ps1 -NacosAddr 192.168.177.128:8848

# 2) 启动：服务注册到 Nacos，网关路由由 http://localhost:808x 切换为 lb://mycloud-xxx-service
powershell -File scripts\start-all.ps1 -Nacos -NacosAddr 192.168.177.128:8848
```

配置分层、密码轮换、Compose 固化见 [docs/CONFIG.md](docs/CONFIG.md)；Nacos 安装排障见 [docs/NACOS.md](docs/NACOS.md)。

## 搜索

链路细节、事件格式、ES 运维见 [docs/SEARCH.md](docs/SEARCH.md)。常用接口：

```powershell
# 搜索（q 必填，type 可选：note/diary/message/album/todo/file/song，size 上限 20）
curl.exe "http://127.0.0.1:8090/search?q=MyBatis&type=note"

# 返回
# {"code":200,"data":{"total":1,"page":1,"size":10,"list":[{
#   "type":"note","bizId":3,"title":null,
#   "snippet":"<em>MyBatis</em> 多参数方法一定要加 @Param，否则 XML 里的 #{} 解析不到参数名。",
#   "score":1.44}]}}

# 手动全量回填（幂等；normal 情况下启动时会自动跑一次）
curl.exe -X POST http://127.0.0.1:8090/search/admin/reindex

# 死信队列积压 / 手动重放
curl.exe http://127.0.0.1:8090/search/admin/dlq
curl.exe -X POST "http://127.0.0.1:8090/search/admin/dlq/replay?max=10"
```

启用搜索需要 ES（可选 RabbitMQ）：

```ini
# secrets/local.env（已 gitignore，start-all 会自动载入）
MQ_ENABLED=true
MQ_HOST=192.168.177.128
MQ_PORT=5672
MQ_USER=root
MQ_PASS=***
ES_ENABLED=true
ES_URIS=http://192.168.177.128:9200
```

## 构建与测试

```powershell
mvn -B test                                  # 47 个单测（9 个测试类），不需要 MySQL/Redis/ES
mvn -B -DskipTests package                   # 出 10 个 jar
mvn -B -f myCloud-common/pom.xml install     # 改过 common 必须先 install，再重启服务
```

GitHub Actions（`.github/workflows/ci.yml`）在每次 push / PR 到 `main` 时执行 `mvn test` + `package`。

## 健康检查与接口文档

| 项 | 地址 |
|---|---|
| 健康探针 | `http://127.0.0.1:8080..8088/actuator/health`（只暴露 health） |
| ES 探针 | `http://127.0.0.1:8090/actuator/health/elasticsearch`（ES 挂了返回 503） |
| Swagger UI | `http://127.0.0.1:8081..8088/swagger-ui/index.html` |
| OpenAPI JSON | `http://127.0.0.1:8081..8088/v3/api-docs` |
| 前端页面 | `http://127.0.0.1:5500/{index,home,message,note,diary,album,todo,file,song,search}.html` |

网关是 WebFlux，仅提供 `/actuator/health`，不接入 springdoc。

## 目录结构

```
.
├─ .github/workflows/ci.yml      # CI：mvn test + package
├─ docs/
│  ├─ images/                    # README 截图
│  ├─ NACOS.md                   # Nacos 安装与服务发现排障
│  ├─ CONFIG.md                  # 配置分层 / 密码轮换 / Compose
│  └─ SEARCH.md                  # 搜索链路、ES 运维、事件与回填
├─ infra/
│  ├─ docker-compose.yml         # MySQL 8 + Redis 7 + Nacos 2.2.3（可选）
│  ├─ .env.example
│  └─ nacos/mycloud-common.yaml  # 推送到 Nacos 的共享配置
├─ scripts/
│  ├─ start-all.ps1              # 一键启动（支持 -Nacos/-LogDir/-Skip* 等）
│  ├─ health.ps1                 # 自检：10 个健康探针 + 前端 + 网关 401
│  ├─ bump-web-version.ps1       # 统一 bump 前端 ?v= 版本号
│  ├─ nacos-push-config.ps1
│  ├─ serve_nocache.py           # no-cache 静态服务器
│  └─ nacos-vm-setup.sh
├─ sql/                          # 建表脚本 + migrate_* 增量脚本
├─ secrets/local.env             # 本机密钥（gitignore）
├─ myCloud-common/               # 公共模块（含 mycloud-defaults.yaml 共享配置）
├─ myCloud-*-service/            # 8 个业务服务 + 网关 + 搜索
└─ myCloud-web/                  # 前端页面
```

## 约定

- 统一返回体 `{code, msg, data}`；异常在 `GlobalExceptionHandler` 统一映射：
  业务异常 400、参数/格式错误 400、静态资源 404、上传超限 413、未预期异常 500（堆栈只进日志）
- 登录失败 5 次锁定 10 分钟（`login:fail:{username}`，TTL 600s）
- 列表接口统一游标分页，索引为 `(create_time, id)` 复合索引
- 搜索：`q` 必填，`size` 上限 20，`from + size > 10000` 时返回 400 提示（ES `max_result_window`）
- 改 `css/`、`js/` 后必须同步 bump 版本号：
  `powershell -File scripts\bump-web-version.ps1`（`-DryRun` 只看不写）
- MySQL 密码不写进仓库：放本机 `secrets/local.env`（已 gitignore）或设 `MYSQL_PASSWORD`
- 配置分层：Nacos（可选）> 环境变量 > `mycloud-defaults.yaml` > 代码默认值，详见 [docs/CONFIG.md](docs/CONFIG.md)
- SQL 日志由 `logging.level.com.fyf.mapper` 控制（默认 debug）

## 踩过的坑

| 现象 | 原因 | 解决 |
|---|---|---|
| 经 Nginx 访问，登录/注册 POST 全 **403、响应体 0 字节**（GET 正常） | 网关 CORS 白名单没有线上 Origin；浏览器对 POST 也会带 `Origin` | 白名单加 `http://8.159.153.172:8080`；用 Nginx `access.log` 定位（GET 200 / POST 403） |
| `nginx -t` 报 `conflicting server name "_"`，打开是默认页或 404 | 发行版自带的 `server { listen 80; server_name _; }` 抢了 80 | 换成精简 `nginx.conf`（只保留 `include conf.d/*.conf`） |
| 隧道断开时页面停在 502，看不到离线页 | `error_page` 默认保留原状态码 | `error_page 502 503 504 =200 /offline.html`，且只写进 `location /`（API 保持真实 502） |
| ES 8 打不开 7.x 的数据目录 | 索引格式不兼容 | 新建卷 + `_reindex from remote`；`reindex.remote.whitelist` 必须写进容器启动参数 |
| 搜索翻到很深的分页直接 400 | ES `max_result_window = 10000` | `from + size > 10000` 提前拦截并返回中文提示；前端到上限自动停止加载 |
| broker 挂掉时写接口要等 3 秒 | MQ 同步发送阻塞主流程 | 改成单线程 + 有界队列异步发送，实测 `POST /note` 270ms |
| FinalShell / JetBrains 连不上，报「认证失败」 | 底层 JSch 不支持 ed25519，也不认 `BEGIN OPENSSH PRIVATE KEY` | 另生成 RSA 4096，用 `ssh-keygen -p -m PEM` 转成 PEM，客户端选 PEM 私钥 |
| 站长登录后所有写按钮消失 | `initTopbar` 只判断一次角色；登录接口只返回 token，`localStorage` 里还没有 `owner` | 登录用户进页面时异步拉 `/user/me`，拿到 `owner` 后再 `applyRoleClass()` |
| 单独重启某个服务后 `health` 503、接口 500 | 手动 `Start-Process mvn` 绕过了 `start-all.ps1`，没有注入 `secrets/local.env` 的环境变量（`MYSQL_PASSWORD` 为空） | 启动前先逐行 `Set-Item Env:` 加载 `local.env`，或直接用 `start-all.ps1` |
