package com.fyf.index;

import com.fyf.event.SearchEvent;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 内存版索引：把事件放进环形缓冲，并提供计数。
 * <p>
 * 目的：在没有 Elasticsearch 的情况下先把「业务 → MQ → 消费者」这条链路跑通并可观测；
 * 换成 ES 时只需提供另一个 {@link SearchIndexer} 实现。
 */
@Component
public class InMemorySearchIndexer implements SearchIndexer {

    /** 最多保留的事件条数 */
    private static final int MAX_EVENTS = 200;

    private final ConcurrentLinkedDeque<SearchEvent> events = new ConcurrentLinkedDeque<>();
    private final ConcurrentHashMap<String, AtomicInteger> counters = new ConcurrentHashMap<>();

    @Override
    public void apply(SearchEvent event) {
        if (event.getIndex() == null || event.getIndex().isBlank() || event.getOp() == null) {
            throw new IllegalArgumentException("搜索事件缺少 index 或 op");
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
}
