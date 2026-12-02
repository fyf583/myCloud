package com.fyf.controller;

import com.fyf.dto.SearchPage;
import com.fyf.dto.SearchQuery;
import com.fyf.exception.SearchException;
import com.fyf.index.SearchIndexer;
import com.fyf.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 搜索接口（真正的用户入口）。
 * <pre>
 * GET /search?q=分页&amp;type=note&amp;page=1&amp;size=10
 * </pre>
 * {@code q} 必填，{@code type} 为空表示搜全部模块；{@code size} 上限 20。
 * 经网关访问需要 token（网关照常校验）。
 */
@RestController
@RequestMapping("/search")
public class SearchController {

    private final SearchIndexer searchIndexer;

    public SearchController(SearchIndexer searchIndexer) {
        this.searchIndexer = searchIndexer;
    }

    @GetMapping
    public Result<SearchPage> search(@RequestParam(value = "q", required = false) String q,
                                     @RequestParam(value = "type", required = false) String type,
                                     @RequestParam(value = "page", defaultValue = "1") int page,
                                     @RequestParam(value = "size", defaultValue = "10") int size) {
        if (q == null || q.isBlank()) {
            throw new SearchException("搜索关键词不能为空");
        }
        SearchQuery query = SearchQuery.builder()
                .q(q.trim())
                .type(type == null || type.isBlank() ? null : type.trim())
                .page(page)
                .size(size)
                .build();
        // ES 的 max_result_window 限制：翻得太深会 400，这里提前给出可读提示
        if (query.isTooDeep()) {
            throw new SearchException("搜索结果过深，请使用更精确的关键词");
        }
        return Result.success(searchIndexer.search(query));
    }
}