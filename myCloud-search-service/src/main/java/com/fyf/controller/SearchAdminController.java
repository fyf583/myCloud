package com.fyf.controller;

import com.fyf.result.Result;
import com.fyf.service.DlqService;
import com.fyf.service.ReindexService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 索引与死信运维接口。
 * <pre>
 * POST /search/admin/reindex            全量回填（推荐）
 * GET  /search/admin/reindex            同上，方便浏览器/curl 直接触发
 * GET  /search/admin/dlq                死信队列积压条数
 * POST /search/admin/dlq/replay?max=10  手动重放死信（最多 100 条）
 * </pre>
 * 经网关访问需要 token；回填幂等（按 type:bizId 覆盖）。
 */
@RestController
@RequestMapping("/search/admin")
public class SearchAdminController {

    private final ReindexService reindexService;

    /** MQ 关闭时 DlqService 不存在，所以用 ObjectProvider 按需取 */
    private final ObjectProvider<DlqService> dlqServiceProvider;

    public SearchAdminController(ReindexService reindexService,
                                 ObjectProvider<DlqService> dlqServiceProvider) {
        this.reindexService = reindexService;
        this.dlqServiceProvider = dlqServiceProvider;
    }

    @PostMapping("/reindex")
    public Result<Map<String, Integer>> reindex() {
        return Result.success(reindexService.reindexAll());
    }

    @GetMapping("/reindex")
    public Result<Map<String, Integer>> reindexByGet() {
        return Result.success(reindexService.reindexAll());
    }

    @GetMapping("/dlq")
    public Result<Object> dlq() {
        DlqService dlqService = dlqServiceProvider.getIfAvailable();
        if (dlqService == null) {
            return Result.fail(400, "MQ 未启用（mycloud.mq.enabled=false）");
        }
        return Result.success(dlqService.stats());
    }

    @PostMapping("/dlq/replay")
    public Result<Object> replayDlq(@RequestParam(value = "max", defaultValue = "10") int max) {
        DlqService dlqService = dlqServiceProvider.getIfAvailable();
        if (dlqService == null) {
            return Result.fail(400, "MQ 未启用（mycloud.mq.enabled=false）");
        }
        return Result.success(dlqService.replay(max));
    }
}
