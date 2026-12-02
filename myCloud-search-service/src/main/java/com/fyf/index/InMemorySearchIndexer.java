package com.fyf.index;

import com.fyf.dto.SearchHit;
import com.fyf.dto.SearchPage;
import com.fyf.dto.SearchQuery;
import com.fyf.event.SearchEvent;
import com.fyf.event.SearchOp;
import com.fyf.util.Snippets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 内存版索引：既保存「文档」（供查询），也保存「最近事件」（供联调）。
 * <p>
 * 目的：在没有 Elasticsearch 的情况下把「业务 → MQ → 消费者 → 搜索」整条链路跑通；
 * {@code mycloud.search.es-enabled=true} 时本 Bean 不注册，由 {@link ElasticsearchIndexer} 接管。
 * <p>
 * 语义与 ES 版保持一致：
 * <ul>
 *   <li>文档 id 为 {@code type:bizId}，UPSERT 覆盖、DELETE 移除</li>
 *   <li>事件 payload 只带变更字段，所以要先合并旧文档</li>
 *   <li>片段高亮统一由 {@link Snippets} 生成</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(prefix = "mycloud.search", name = "es-enabled", havingValue = "false", matchIfMissing = true)
public class InMemorySearchIndexer implements SearchIndexer {

    /** 最多保留的事件条数 */
    private static final int MAX_EVENTS = 200;

    private final ConcurrentLinkedDeque<SearchEvent> events = new ConcurrentLinkedDeque<>();
    private final ConcurrentHashMap<String, AtomicInteger> counters = new ConcurrentHashMap<>();

    /** 文档存储：id = type:bizId */
    private final ConcurrentHashMap<String, SearchDocument> documents = new ConcurrentHashMap<>();

    @Override
    public void apply(SearchEvent event) {
        if (event.getIndex() == null || event.getIndex().isBlank() || event.getOp() == null) {
            throw new IllegalArgumentException("搜索事件缺少 index 或 op");
        }
        String docId = SearchDocument.docId(event.getIndex(), event.getId());
        if (event.getOp() == SearchOp.DELETE) {
            documents.remove(docId);
        } else {
            documents.compute(docId, (key, old) -> merge(event, old));
        }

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
    public SearchPage search(SearchQuery query) {
        String keyword = query.getQ() == null ? "" : query.getQ().trim();
        String lowerKeyword = keyword.toLowerCase();
        String type = query.getType();

        List<SearchHit> hits = new ArrayList<>();
        for (SearchDocument doc : documents.values()) {
            if (type != null && !type.isBlank() && !type.equals(doc.getType())) {
                continue;
            }
            String title = doc.getTitle() == null ? "" : doc.getTitle();
            String content = doc.getContent() == null ? "" : doc.getContent();

            int score = countOccurrences(title.toLowerCase(), lowerKeyword) * 2
                    + countOccurrences(content.toLowerCase(), lowerKeyword);
            // 关键词非空时，完全没命中的文档不返回
            if (!keyword.isEmpty() && score == 0) {
                continue;
            }
            hits.add(SearchHit.builder()
                    .type(doc.getType())
                    .bizId(doc.getBizId())
                    .title(title)
                    .snippet(Snippets.of(content.isBlank() ? title : content, keyword))
                    .score((double) score)
                    .build());
        }

        hits.sort(Comparator.comparing(SearchHit::getScore, Comparator.reverseOrder())
                .thenComparing(h -> h.getBizId() == null ? 0L : h.getBizId(), Comparator.reverseOrder()));

        int page = query.normalizedPage();
        int size = query.normalizedSize();
        int from = Math.min((page - 1) * size, hits.size());
        int to = Math.min(from + size, hits.size());
        return SearchPage.builder()
                .total(hits.size())
                .page(page)
                .size(size)
                .list(new ArrayList<>(hits.subList(from, to)))
                .build();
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

    /** 统计关键词出现次数（不重叠） */
    private static int countOccurrences(String text, String keyword) {
        if (text == null || text.isEmpty() || keyword == null || keyword.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        int idx;
        while ((idx = text.indexOf(keyword, from)) >= 0) {
            count++;
            from = idx + keyword.length();
        }
        return count;
    }
}
