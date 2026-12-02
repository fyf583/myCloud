package com.fyf.controller;

import com.fyf.dto.SearchPage;
import com.fyf.dto.SearchQuery;
import com.fyf.exception.SearchException;
import com.fyf.index.SearchIndexer;
import com.fyf.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * <p>
 * 错误约定：
 * <ul>
 *   <li>关键词为空 / 翻页过深 → 抛 {@link SearchException}，全局处理器转 400（用户输入问题）</li>
 *   <li>ES 或索引不可用 → 这里直接兜住，返回 <b>503 + 中文提示</b>，
 *       避免走到全局兜底变成「服务器开小差了」，让用户误以为整个系统挂了</li>
 * </ul>
 */
@RestController
@RequestMapping("/search")
public class SearchController {

    private static final Logger log = LoggerFactory.getLogger(SearchController.class);

    private final SearchIndexer searchIndexer;

    public SearchController(SearchIndexer searchIndexer) {
        this.searchIndexer = searchIndexer;
    }

    @GetMapping
    public ResponseEntity<Result<SearchPage>> search(
            @RequestParam(value = "q", required = false) String q,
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

        try {
            return ResponseEntity.ok(Result.success(searchIndexer.search(query)));
        } catch (Exception e) {
            // ES 连不上 / 索引损坏等：只影响搜索，不影响其他模块
            log.error("搜索执行失败（索引不可用）：q={} type={}", q, type, e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Result.fail(HttpStatus.SERVICE_UNAVAILABLE.value(),
                            "搜索服务暂不可用，请稍后重试"));
        }
    }
}
