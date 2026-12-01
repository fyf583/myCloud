package com.fyf.index;

import com.fyf.event.SearchEvent;

import java.util.List;
import java.util.Map;

/**
 * 索引写入抽象。
 * <p>
 * 当前只有内存实现 {@link InMemorySearchIndexer}；接 Elasticsearch 时新增一个实现类（例如
 * {@code ElasticsearchIndexer}），并把内存实现降级为 {@code @ConditionalOnMissingBean} 的兜底即可，
 * 业务侧（note 等）和消费者代码都不用改。
 */
public interface SearchIndexer {

    /** 应用一条事件（UPSERT / DELETE 幂等） */
    void apply(SearchEvent event);

    /** 最近收到的事件（新的在前），用于联调 */
    List<SearchEvent> recent(int limit);

    /** 各索引累计处理条数 */
    Map<String, Integer> stats();
}
