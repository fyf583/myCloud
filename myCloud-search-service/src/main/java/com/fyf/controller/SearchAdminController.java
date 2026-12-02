package com.fyf.controller;

import com.fyf.result.Result;
import com.fyf.service.ReindexService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 索引运维接口。
 * <pre>
 * POST /search/admin/reindex   全量回填（推荐）
 * GET  /search/admin/reindex   同上，方便浏览器/curl 直接触发
 * </pre>
 * 经网关访问需要 token；重复执行幂等（按 type:bizId 覆盖）。
 */
@RestController
@RequestMapping("/search/admin")
public class SearchAdminController {

    private final ReindexService reindexService;

    public SearchAdminController(ReindexService reindexService) {
        this.reindexService = reindexService;
    }

    @PostMapping("/reindex")
    public Result<Map<String, Integer>> reindex() {
        return Result.success(reindexService.reindexAll());
    }

    @GetMapping("/reindex")
    public Result<Map<String, Integer>> reindexByGet() {
        return Result.success(reindexService.reindexAll());
    }
}