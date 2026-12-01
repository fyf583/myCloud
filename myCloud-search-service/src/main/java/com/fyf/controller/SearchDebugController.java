package com.fyf.controller;

import com.fyf.event.SearchEvent;
import com.fyf.index.SearchIndexer;
import com.fyf.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 联调用接口（不是最终搜索 API）。
 * <pre>
 * GET /search/debug/events?limit=20   最近收到的事件（新的在前）
 * GET /search/debug/stats             各索引累计处理条数
 * </pre>
 * 真正的 {@code GET /search?q=} 等接好 Elasticsearch 后再加。
 */
@RestController
@RequestMapping("/search/debug")
public class SearchDebugController {

    private final SearchIndexer searchIndexer;

    public SearchDebugController(SearchIndexer searchIndexer) {
        this.searchIndexer = searchIndexer;
    }

    @GetMapping("/events")
    public Result<List<SearchEvent>> events(@RequestParam(value = "limit", defaultValue = "20") int limit) {
        return Result.success(searchIndexer.recent(limit));
    }

    @GetMapping("/stats")
    public Result<Map<String, Integer>> stats() {
        return Result.success(searchIndexer.stats());
    }
}
