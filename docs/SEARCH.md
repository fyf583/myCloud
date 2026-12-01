# myCloud · 搜索链路（S3.1：MQ 部分）

> 当前只实现了「业务服务 → RabbitMQ → search-service」这条链路，**还没有接 Elasticsearch**。
> 索引实现是一个内存缓冲（`InMemorySearchIndexer`），用来先跑通链路并观察事件；
> 接 ES 时只需新增一个 `SearchIndexer` 实现，业务侧与消费者代码都不用改。

## 1. 链路

```
note-service（其他服务后续接入）
   │  写操作成功后发事件（有事务则 afterCommit）
   ▼
RabbitMQ  exchange: mycloud.search (topic)
   ├── queue: mycloud.search.queue      ← 消费成功即 ack
   └── 失败 → mycloud.search.dlx → queue: mycloud.search.queue.dlq
   ▼
mycloud-search-service:8090
   └── SearchEventConsumer → SearchIndexer（当前：InMemorySearchIndexer）
```

路由键：`{索引名}.{操作}`，例如 `note.upsert`、`note.delete`；绑定用 `#` 全收。

## 2. 开关与配置

事件发布**默认关闭**，关闭时不会向 broker 建立任何连接。

| 变量 | 默认 | 说明 |
|---|---|---|
| `MQ_ENABLED` | `false` | `true` 才发事件 / 启动消费者 / 声明队列 |
| `MQ_HOST` | `localhost` | broker 地址 |
| `MQ_PORT` | `5672` | |
| `MQ_USER` / `MQ_PASS` | `guest` / `guest` | |

这些变量放在仓库根目录的 `secrets/local.env`（已 gitignore），`scripts/start-all.ps1` 启动时自动载入并注入所有子进程：

```ini
MQ_ENABLED=true
MQ_HOST=192.168.177.128
MQ_PORT=5672
MQ_USER=root
MQ_PASS=123456
```

## 3. 事件格式

```json
{
  "index": "note",
  "op": "UPSERT",            // UPSERT | DELETE
  "id": 8,
  "payload": { "content": "S3 mq pipeline check" },
  "occurredAt": 1796138636000
}
```

- `payload` 只带非空字段：新建带 `content`+`typeId`，修改带 `content`，分组变更带 `typeId`，删除时为空
- 消费者按 `(index, id)` 幂等处理，重复投递不会产生重复数据

## 4. 联调接口（不含真正的搜索）

| 接口 | 说明 |
|---|---|
| `GET /search/debug/events?limit=20` | 最近收到的事件，新的在前 |
| `GET /search/debug/stats` | 各索引累计处理条数 |

经网关访问：`http://127.0.0.1:8080/search/debug/stats`（需要 token）；
直连服务：`http://127.0.0.1:8090/search/debug/stats`。

> 真正的 `GET /search?q=&type=&page=` 等接好 ES 后再加，届时才需要改前端。

## 5. 已验证行为（2026-12-01）

| 场景 | 结果 |
|---|---|
| 新建笔记 | 消费者收到 `note/UPSERT`，`payload.content` 正确，stats `note=1` |
| 修改笔记 | 同一 id 收到新的 `note/UPSERT`，内容为新值 |
| 删除笔记 | 收到 `note/DELETE` |
| 消费完队列 | `mycloud.search.queue` 消息数回到 0 |
| 声明拓扑 | broker 上出现 `mycloud.search.queue`、`mycloud.search.queue.dlq` |
| 单测 | 发布器（关闭不发/路由键正确/异常不外抛）、内存索引器（顺序/计数/非法事件） |

> 已有的 `letter.event.queue*` 是另一个项目的队列，本方案不会读写它们。

## 6. 接 Elasticsearch 的两个选择

唯一的接缝是 `SearchIndexer` 接口（`apply / recent / stats`）。

### 6.1 沿用 7.x（改动最小）

- 容器：复用现有 `es` 容器，镜像可升到 7.17.x（修复 7.12.1 的 Log4Shell，数据卷 `es-data` 可原地升级）
- 客户端：`org.elasticsearch.client:elasticsearch-rest-client:7.17.x`（**不要**用 spring-data-elasticsearch 5.x，它只支持 ES 8）
- 新增 `ElasticsearchIndexer implements SearchIndexer`，写 `_doc/{id}` 与 `_delete_by_query`

### 6.2 上 8.x（与 Spring Boot 3.2 原生对齐）

- 新建 ES 8.13 容器（不动旧容器），使用 `spring-boot-starter-data-elasticsearch`（Boot 3.2 自带 5.2.x，支持 ES 8）
- 新增 `ElasticElasticsearchIndexer`，把 `InMemorySearchIndexer` 改成 `@ConditionalOnMissingBean` 兜底
- 注意 VM 内存：3.7G 下同时跑 Nacos+MySQL+Redis+RabbitMQ+ES 会吃紧，建议扩到 6G 或把 ES 堆降到 512m

### 6.3 接 ES 之后还要做的事

1. `GET /search?q=&type=&page=` + 中文分词（IK）
2. 历史数据回填（一次性把库里已有数据灌进索引）
3. 前端搜索框与结果页（改 css/js 后记得 `scripts/bump-web-version.ps1`）
4. 其他服务（diary / message / album / song）按同样模式发事件

## 7. 排障

| 现象 | 原因 / 解决 |
|---|---|
| 启动日志没有 MQ 连接 | `MQ_ENABLED` 不是 `true`（检查 secrets/local.env 是否被载入） |
| `publisher confirm` 告警但接口 200 | 符合设计：发布失败只记 WARN，不影响业务 |
| 消费者一直没反应 | 确认 `mycloud.search.queue` 在 broker 上存在、消费者日志有 `Created new connection` |
| 消息进 DLQ | 事件 JSON 解析失败或缺 `index`/`op`，看 search-service 的 ERROR 日志 |
| 服务启动报多个 Queue bean | 拓扑里注入 Queue/Exchange 必须用 `@Qualifier`（两个 Queue 类型 bean） |
