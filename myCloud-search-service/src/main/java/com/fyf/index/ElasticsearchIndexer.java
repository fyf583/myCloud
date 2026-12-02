package com.fyf.index;

import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import com.fyf.dto.SearchPage;
import com.fyf.dto.SearchQuery;
import com.fyf.event.SearchEvent;
import com.fyf.event.SearchOp;
import com.fyf.util.Snippets;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Elasticsearch 版索引（{@code mycloud.search.es-enabled=true} 时生效）。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>事件 payload 只带「变更过的字段」，所以 UPSERT 要先读旧文档再合并，
 *       否则「只改分组」的事件会把正文覆盖成空</li>
 *   <li>文档 id 是 {@code type:bizId}，重复投递天然幂等</li>
 *   <li>DELETE 时文档不存在（404）不算错误，直接忽略</li>
 *   <li>写 ES 失败向上抛，交给 {@code SearchEventConsumer} 转死信队列，不静默丢数据</li>
 * </ul>
 * {@code recent/stats} 是给联调接口用的运行态视图，与 ES 无关，这里仍保存在内存里。
 */
@Component
@ConditionalOnProperty(prefix = "mycloud.search", name = "es-enabled", havingValue = "true")
public class ElasticsearchIndexer implements SearchIndexer {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchIndexer.class);

    /** 最多保留的事件条数（仅用于 /search/debug/events） */
    private static final int MAX_EVENTS = 200;

    private final ElasticsearchOperations operations;

    private final ConcurrentLinkedDeque<SearchEvent> events = new ConcurrentLinkedDeque<>();
    private final ConcurrentHashMap<String, AtomicInteger> counters = new ConcurrentHashMap<>();

    public ElasticsearchIndexer(ElasticsearchOperations operations) {
        this.operations = operations;
    }

    /**
     * 启动时确保索引存在。ES 暂时连不上时只告警，不阻止服务启动
     * （MQ 消息会积压在队列里，等 ES 恢复后继续消费）。
     */
    @PostConstruct
    public void ensureIndex() {
        try {
            IndexOperations indexOps = operations.indexOps(SearchDocument.class);
            if (!indexOps.exists()) {
                indexOps.createWithMapping();
                log.info("已创建 Elasticsearch 索引 {}", SearchDocument.class);
            }
        } catch (Exception e) {
            log.warn("Elasticsearch 索引初始化失败（服务继续启动，写入时会重试）：{}", e.getMessage());
        }
    }

    @Override
    public void apply(SearchEvent event) {
        if (event.getIndex() == null || event.getIndex().isBlank() || event.getOp() == null) {
            throw new IllegalArgumentException("搜索事件缺少 index 或 op");
        }
        String docId = SearchDocument.docId(event.getIndex(), event.getId());
        try {
            if (event.getOp() == SearchOp.DELETE) {
                deleteQuietly(docId);
            } else {
                SearchDocument existing = operations.get(docId, SearchDocument.class);
                operations.save(merge(event, existing));
            }
        } catch (Exception e) {
            // 不吞异常：消费者会 reject 并转入死信队列，保证数据不丢
            throw new IllegalStateException("写入 Elasticsearch 失败：" + docId, e);
        }
        record(event);
    }

    /** 文档不存在时视为删除成功：先 exists 再 delete，避免依赖具体异常类型 */
    private void deleteQuietly(String docId) {
        if (operations.exists(docId, SearchDocument.class)) {
            operations.delete(docId, SearchDocument.class);
        } else {
            log.debug("删除的文档本就不存在，忽略：{}", docId);
        }
    }

    /** 事件只带变更字段，合并到已有文档（不存在则新建） */
    private SearchDocument merge(SearchEvent event, SearchDocument existing) {
        Map<String, Object> payload = event.getPayload() == null ? Map.of() : event.getPayload();
        SearchDocument doc = existing != null ? existing : SearchDocument.builder()
                .id(SearchDocument.docId(event.getIndex(), event.getId()))
                .type(event.getIndex())
                .bizId(event.getId())
                .build();

        Object title = payload.get("title");
        if (title != null) {
            doc.setTitle(String.valueOf(title));
        }
        Object content = payload.get("content");
        if (content != null) {
            doc.setContent(String.valueOf(content));
        }
        doc.setOccurredAt(event.getOccurredAt() > 0 ? event.getOccurredAt() : System.currentTimeMillis());
        return doc;
    }

    private void record(SearchEvent event) {
        events.addFirst(event);
        while (events.size() > MAX_EVENTS) {
            events.pollLast();
        }
        counters.computeIfAbsent(event.getIndex(), k -> new AtomicInteger()).incrementAndGet();
    }

    @Override
    public List<SearchEvent> recent(int limit) {
        int size = limit <= 0 ? 20 : Math.min(limit, MAX_EVENTS);
        return events.stream().limit(size).collect(Collectors.toList());
    }

    @Override
    public Map<String, Integer> stats() {
        Map<String, Integer> result = new TreeMap<>();
        counters.forEach((index, counter) -> result.put(index, counter.get()));
        return result;
    }

    @Override
    public void applyBatch(List<SearchEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        List<IndexQuery> upserts = new ArrayList<>(events.size());
        for (SearchEvent event : events) {
            if (event.getOp() == SearchOp.DELETE) {
                deleteQuietly(SearchDocument.docId(event.getIndex(), event.getId()));
            } else {
                upserts.add(new IndexQueryBuilder()
                        .withId(SearchDocument.docId(event.getIndex(), event.getId()))
                        .withObject(toDocument(event))
                        .build());
            }
        }
        if (!upserts.isEmpty()) {
            try {
                operations.bulkIndex(upserts, SearchDocument.class);
            } catch (Exception e) {
                throw new IllegalStateException("批量写入 Elasticsearch 失败（" + upserts.size() + " 条）", e);
            }
        }
        events.forEach(this::record);
    }

    /** 批量写入用在回填场景：每条都是完整数据，不需要先读旧文档合并 */
    private SearchDocument toDocument(SearchEvent event) {
        Map<String, Object> payload = event.getPayload() == null ? Map.of() : event.getPayload();
        Object title = payload.get("title");
        Object content = payload.get("content");
        return SearchDocument.builder()
                .id(SearchDocument.docId(event.getIndex(), event.getId()))
                .type(event.getIndex())
                .bizId(event.getId())
                .title(title == null ? null : String.valueOf(title))
                .content(content == null ? null : String.valueOf(content))
                .occurredAt(event.getOccurredAt() > 0 ? event.getOccurredAt() : System.currentTimeMillis())
                .build();
    }

    @Override
    public SearchPage search(SearchQuery query) {
        int page = query.normalizedPage();
        int size = query.normalizedSize();
        String keyword = query.getQ() == null ? "" : query.getQ().trim();
        String type = query.getType();

        NativeQuery nativeQuery = NativeQuery.builder()
                .withQuery(q -> q.bool(b -> {
                    if (keyword.isEmpty()) {
                        b.must(m -> m.matchAll(mm -> mm));
                    } else {
                        // title 权重更高；MostFields 让「分页」这类词在标题/正文里都参与打分
                        b.must(m -> m.multiMatch(mm -> mm
                                .query(keyword)
                                .fields("title^2", "content")
                                .type(TextQueryType.MostFields)));
                    }
                    if (type != null && !type.isBlank()) {
                        b.filter(f -> f.term(t -> t.field("type").value(type)));
                    }
                    return b;
                }))
                .withPageable(PageRequest.of(page - 1, size))
                .build();

        SearchHits<SearchDocument> hits = operations.search(nativeQuery, SearchDocument.class);
        List<com.fyf.dto.SearchHit> list = hits.getSearchHits().stream()
                .map(hit -> {
                    SearchDocument doc = hit.getContent();
                    String text = doc.getContent() == null || doc.getContent().isBlank()
                            ? doc.getTitle() : doc.getContent();
                    return com.fyf.dto.SearchHit.builder()
                            .type(doc.getType())
                            .bizId(doc.getBizId())
                            .title(doc.getTitle())
                            .snippet(Snippets.of(text, keyword))
                            .score((double) hit.getScore())
                            .build();
                })
                .toList();

        return SearchPage.builder()
                .total(hits.getTotalHits())
                .page(page)
                .size(size)
                .list(list)
                .build();
    }
}