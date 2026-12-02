package com.fyf.index;

import com.fyf.dto.SearchPage;
import com.fyf.dto.SearchQuery;
import com.fyf.event.SearchEvent;

import java.util.List;
import java.util.Map;

/**
 * 索引写入抽象。
 * <p>
 * 两个实现：
 * <ul>
 *   <li>{@link InMemorySearchIndexer}：默认，{@code mycloud.search.es-enabled=false}</li>
 *   <li>{@link ElasticsearchIndexer}：{@code mycloud.search.es-enabled=true}</li>
 * </ul>
 * 业务侧（note 等）与消费者代码不感知具体实现。
 */
public interface SearchIndexer {

    /** 应用一条事件（UPSERT / DELETE 幂等） */
    void apply(SearchEvent event);

    /** 最近收到的事件（新的在前），用于联调 */
    List<SearchEvent> recent(int limit);

    /** 各索引累计处理条数 */
    Map<String, Integer> stats();

    /** 分页查询（内存实现按包含匹配，ES 实现用 multi_match） */
    SearchPage search(SearchQuery query);

    /**
     * 批量写入。默认逐条调用 {@link #apply}；
     * ES 实现会用它做 {@code _bulk}，把回填的 N 次 HTTP 往返压成 1 次。
     */
    default void applyBatch(List<SearchEvent> events) {
        if (events == null) {
            return;
        }
        events.forEach(this::apply);
    }
}
