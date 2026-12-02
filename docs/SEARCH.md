# myCloud · 搜索链路（S3）

> 状态：**已接入 Elasticsearch 8.13.4**（2026-12-02）。消息走 RabbitMQ，索引写入/查询走 ES；
> `ES_ENABLED=false` 时自动降级为内存索引，业务与消费者代码不变。

## 1. 链路

```
业务服务（note / diary / message / album / song / todo）
   │  写库成功后发事件（有事务则 afterCommit；失败只 WARN，不影响业务）
   ▼
RabbitMQ  exchange: mycloud.search (topic)
   ├── queue: mycloud.search.queue      ← 消费成功即 ack
   └── 失败 → mycloud.search.dlx → queue: mycloud.search.queue.dlq
   ▼
mycloud-search-service:8090
   ├── SearchEventConsumer
   ├── ElasticsearchIndexer  → ES 索引 mycloud_search（ES_ENABLED=true）
   └── InMemorySearchIndexer → 内存（ES_ENABLED=false 或缺省）
```

路由键：`{索引名}.{操作}`，例如 `note.upsert`、`note.delete`；绑定用 `#` 全收。

## 2. 开关与配置

| 变量 | 默认 | 说明 |
|---|---|---|
| `MQ_ENABLED` | `false` | `true` 才发事件 / 启动消费者 / 声明队列 |
| `MQ_HOST` / `MQ_PORT` | `localhost` / `5672` | broker 地址 |
| `MQ_USER` / `MQ_PASS` | `guest` / `guest` | |
| `ES_ENABLED` | `false` | `true` 写 Elasticsearch；`false` 走内存索引 |
| `ES_URIS` | `http://localhost:9200` | ES 地址（当前 VM：`http://192.168.177.128:9200`） |
| `MQ_HEALTH_ENABLED` | `false` | 是否把 RabbitMQ 纳入 `/actuator/health` |
| `MYCLOUD_MQ_ASYNC` | `true` | 异步发送事件；broker 挂掉时写接口不再等连接超时（实测 3s → 0.27s） |
| `REINDEX_ON_STARTUP` | `true` | search-service 启动后自动全量回填（补 MQ 丢事件，几十条 <1 秒） |

这些都放在仓库根目录 `secrets/local.env`（已 gitignore），`scripts/start-all.ps1` 启动时自动载入并注入所有子进程：

```ini
MYSQL_PASSWORD=***
MQ_ENABLED=true
MQ_HOST=192.168.177.128
MQ_PORT=5672
MQ_USER=root
MQ_PASS=***
ES_ENABLED=true
ES_URIS=http://192.168.177.128:9200
```

## 3. 事件格式

```json
{
  "index": "note",
  "op": "UPSERT",            // UPSERT | DELETE
  "id": 8,
  "payload": { "content": "S3 mq pipeline check", "title": "可选标题" },
  "occurredAt": 1796138636000
}
```

- `payload` 只带**变更过的字段**：消费者写入前会先读旧文档合并，所以「只改分组」不会把正文清空
- 消费者按 `(index, id)` 幂等：文档 id 固定为 `type:bizId`，重复投递不会产生重复数据
- 各服务 payload 约定：
  | 模块 | title | content |
  |---|---|---|
  | note / diary / message / todo | — | 正文 |
  | album | `photo_name` | `description` |
  | file | `file_name` | `description` |
  | song | `song_name` | `singer`（方便按歌手搜） |

## 4. 接口

| 接口 | 说明 |
|---|---|
| `GET /search?q=&type=&page=&size=` | **真正的搜索**（`q` 必填，`type` 可空，`size` 上限 20） |
| `GET /search/admin/reindex` | 全量回填（`_bulk` 分批写入） |
| `GET /search/admin/dlq` | 死信队列积压条数 |
| `POST /search/admin/dlq/replay?max=10` | 手动重放死信（最多 100 条） |
| `GET /search/debug/events?limit=20` | 最近收到的事件（新的在前） |
| `GET /search/debug/stats` | 各索引累计处理条数 |

返回示例：

```json
{
  "code": 200,
  "data": {
    "total": 1,
    "page": 1,
    "size": 10,
    "list": [{
      "type": "note",
      "bizId": 4,
      "title": null,
      "snippet": "游标<em>分页</em>用 (create_time, id) 做联合游标，比 offset <em>分页</em>更稳定…",
      "score": 5.177
    }]
  }
}
```

- `snippet` 已在后端做过 HTML 转义再包 `<em>`，前端可直接 `innerHTML`（笔记里写 `<script>` 只会显示成文字）
- 经网关访问：`http://127.0.0.1:8080/search?q=分页`（需要 token）；直连：`http://127.0.0.1:8090/search?q=分页`

## 5. 索引设计

| 项 | 值 |
|---|---|
| 索引名 | `mycloud_search`（所有模块共用一个索引） |
| 文档 id | `{type}:{bizId}`，例如 `note:4` |
| 字段 | `type`(keyword) `bizId`(long) `title`/`content`(text + **ik_max_word**，查询用 ik_smart) `occurredAt`(long) |
| 查询 | `multi_match`（`title^2` + `content`，MostFields）+ `term(type)` 过滤 + `from/size` 分页 |
| 高亮 | 应用层生成（内存/ES 两套实现输出一致），避免 ES highlight API 的版本差异 |

## 6. Elasticsearch 运维（VM 192.168.177.128）

| 项 | 值 |
|---|---|
| 版本 | **8.13.4**（2026-12-02 从 7.12.1 升级） |
| 容器 | `es`，`--restart unless-stopped`，端口 `9200/9300` |
| heap | `-Xms512m -Xmx512m`（VM 内存已从 4G 扩到 6G） |
| 安全 | `xpack.security.enabled=false`（**仅本地开发**，生产必须开） |
| 数据卷 | `es-data-8`（新建）；旧 `es-data`（7.12.1 数据）保留不动 |
| 旧数据 | `post_index` 8 条已通过 `_reindex from remote` 迁移到新 ES |
| 分词插件 | **analysis-ik 8.13.4**（`es-plugins` 卷下的 `ik/` 目录），版本必须与 ES 完全一致 |

```bash
# 查看状态
docker ps | grep es
curl -s localhost:9200
curl -s localhost:9200/_cat/indices?v

# 手动启停
docker start es
docker stop es

# 旧版本容器（7.12.1，仅用于回看旧数据，端口 9201）
docker start es-old
```

> 为什么不能直接复用旧数据卷：ES 8 无法打开 7.x 的数据目录（Lucene/索引格式都变了），
> 直接挂载会启动失败。升级必须走 `_reindex from remote` 或「7.12 → 7.17 → 8.x 快照恢复」。

## 7. 已验证行为（2026-12-02）

| 场景 | 结果 |
|---|---|
| ES 升级 | 7.12.1 → 8.13.4，`_cluster/health` = `green` |
| 旧数据迁移 | `post_index` `created: 8, failures: []` |
| 历史回填 | `POST /search/admin/reindex` → note 3 / diary 2 / message 5 / album 1 / file 1 / song 5 / todo 8（共 25 条） |
| 搜索命中 | `q=分页` → `note:4`，snippet 含两处 `<em>分页</em>`，`total=1` |
| MQ UPSERT | 投递 `note.upsert` → 日志收到事件 → ES `_count` 25→26 → 搜索命中 |
| MQ DELETE | 投递 `note.delete` → `_count` 26→25，文档 404 |
| 消费者在线 | `/api/queues/%2F/mycloud.search.queue` 的 `consumer_details[0].active=true` |
| 单测 | search-service 22 个（ES 索引器 7 / 内存 7 / 片段 5 / 查询参数 3），common 22 个 |
| **MQ 完全停掉时写接口** | `POST /note` **270ms**（异步发送，事件丢弃但不阻塞；改造前约 3000ms） |
| **ES 停掉时探针** | `/actuator/health/elasticsearch` → **503 DOWN**；ES 恢复后自动回 UP |
| **毒消息** | 投递 `this-is-not-json` → 进 DLQ（`messages:1`）→ 手动重放 → 又回 DLQ（证明不能自动重放） |
| **批量回填** | 25 条走 `_bulk`，耗时 **753ms**（改造前逐条 25 次 HTTP） |
| **启动自动回填** | search-service 启动 1 秒后日志：`启动自动回填完成：{album=1, diary=2, file=1, message=5, note=3, song=5, todo=8}` |
| **ES 不可用时** | `GET /search` → **HTTP 503** `{"code":503,"msg":"搜索服务暂不可用，请稍后重试"}`；ES 恢复后自动回到 200 |

## 8. 已知限制

1. **中文分词已接 IK**：写入用 `ik_max_word`（细粒度）、查询用 `ik_smart`（粗粒度）。实测
   `游标分页用联合游标更稳定` → `游标/分页/用/联合/游标/更稳/稳定`（standard 是单字）。
   升级 ES 时必须同步换同版本插件，并**删除索引重建 + 回填**（analyzer 不能在线改）。
2. **单节点、无副本**：`yellow` 状态是正常的（副本分片无处分配）。
3. **回填是全量覆盖式写入**：幂等，但数据量大时应改成 bulk + 分批（当前 25 条无压力）。
4. **`snippet` 截取是应用层做的**：长文档只返回命中词附近 ~80 字，不是整篇。
5. **深分页上限 10000**：受 ES `max_result_window` 限制，`from + size > 10000` 时接口返回
   400「搜索结果过深，请使用更精确的关键词」；前端翻到该上限会自动停止「加载更多」。
   确实需要更深时改用 `search_after`（游标）而不是 `from/size`。

## 9. 排障

| 现象 | 原因 / 解决 |
|---|---|
| 启动日志没有 MQ 连接 | `MQ_ENABLED` 不是 `true`（检查 `secrets/local.env` 是否被载入） |
| 搜不到任何东西 | 先看 search-service 启动日志有没有「启动自动回填完成」；没有就手动 `POST /search/admin/reindex` |
| 搜索页提示「搜索服务暂不可用」 | ES 挂了（`/actuator/health/elasticsearch` = DOWN）；`docker start es` 后即恢复 |
| `mycloud_search` 不存在 | 查看 search-service 启动日志「已创建 Elasticsearch 索引」；ES 不可用时只 WARN 不阻止启动 |
| 消息进 DLQ | 事件 JSON 解析失败、缺 `index`/`op`，或 ES 写入失败；看 search-service 的 ERROR 日志 |
| `PRECONDITION_FAILED` | 队列参数与声明不一致（生产者/消费者必须共用 `MqTopology`） |
| ES 容器起不来 | 检查是否误挂了旧卷 `es-data`（必须用 `es-data-8`） |
| VM 内存吃紧 | ES heap 固定 512m；`free -m` 看 available，必要时把 VM 内存再调大 |
| `/actuator/health` 里没有 db | 正常：search-service 显式关闭了 db 探针（搜索不依赖 MySQL，只有回填用） |
| 想单独看 ES 状态 | `GET /actuator/health/elasticsearch`（UP/DOWN）；ES 挂掉时整体 health 返回 503 |
| 死信堆积 | `GET /search/admin/dlq` 看条数；确认 ES 恢复后 `POST /search/admin/dlq/replay?max=50` 重放 |

> 已有的 `letter.event.queue*` / `like.event.queue` 是另一个项目的队列，本方案不会读写它们。
