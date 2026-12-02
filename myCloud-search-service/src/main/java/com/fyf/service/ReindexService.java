package com.fyf.service;

import com.fyf.event.SearchEvent;
import com.fyf.event.SearchOp;
import com.fyf.index.SearchIndexer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * 历史数据回填：把业务库里已有的数据灌进索引。
 * <p>
 * 为什么需要：MQ 事件只覆盖「回填之后」的新增/修改；索引刚建好（或 search-service 重启后内存索引清空）时，
 * 之前的数据是搜不到的。这里直接读 {@code my_cloud} 库（与业务服务同库，只读），
 * 按 (type, bizId) 幂等写入，重复执行不会产生重复文档。
 */
@Service
public class ReindexService {

    private static final Logger log = LoggerFactory.getLogger(ReindexService.class);

    /** 状态语义与各服务的 XxxStatusEnum 保持一致：正常=1，删除=2；todo 为 0 未完成 / 1 已完成 */
    private static final String SQL_NOTE = "SELECT id, note AS content, create_time FROM note WHERE status = 1";
    private static final String SQL_DIARY = "SELECT id, diary AS content, create_time FROM diary WHERE status = 1";
    private static final String SQL_MESSAGE = "SELECT id, message AS content, create_time FROM message WHERE status = 1";
    private static final String SQL_ALBUM = "SELECT id, photo_name AS title, description AS content, create_time FROM album WHERE status = 1";
    private static final String SQL_FILE = "SELECT id, file_name AS title, description AS content, create_time FROM file WHERE status = 1";
    private static final String SQL_SONG = "SELECT id, song_name AS title, singer AS content, create_time FROM song WHERE status = 1";
    private static final String SQL_TODO = "SELECT id, content, create_time FROM todo WHERE status IN (0, 1)";

    private final JdbcTemplate jdbcTemplate;
    private final SearchIndexer searchIndexer;

    /** 启动时是否自动对账（默认开；设为 false 可关闭） */
    @Value("${mycloud.search.reindex-on-startup:true}")
    private boolean reindexOnStartup;

    public ReindexService(JdbcTemplate jdbcTemplate, SearchIndexer searchIndexer) {
        this.jdbcTemplate = jdbcTemplate;
        this.searchIndexer = searchIndexer;
    }

    /**
     * 启动完成后自动对账：把库里的有效数据重灌一遍索引。
     * <p>
     * 为什么需要：MQ 事件是「丢失即丢失」（异步发送、失败只 WARN），
     * broker 或 ES 短暂不可用就会让索引与数据库不一致，表现为「新建的东西搜不到」。
     * 每次启动重灌一遍成本极低（几十条 &lt;1 秒），可以把不一致的窗口缩到「本次运行期间」。
     * <p>
     * 异步执行，不阻塞服务对外可用；失败只 WARN，不影响启动。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void reindexOnStartupIfEnabled() {
        if (!reindexOnStartup) {
            log.info("启动自动回填已关闭（mycloud.search.reindex-on-startup=false）");
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                Map<String, Integer> result = reindexAll();
                log.info("启动自动回填完成：{}", result);
            } catch (Exception e) {
                log.warn("启动自动回填失败（不影响服务启动，可稍后手动 POST /search/admin/reindex）：{}",
                        e.getMessage());
            }
        });
    }

    /** 全量回填，返回各模块写入条数 */
    public Map<String, Integer> reindexAll() {
        Map<String, Integer> result = new TreeMap<>();
        result.put("note", reindex("note", SQL_NOTE));
        result.put("diary", reindex("diary", SQL_DIARY));
        result.put("message", reindex("message", SQL_MESSAGE));
        result.put("album", reindex("album", SQL_ALBUM));
        result.put("file", reindex("file", SQL_FILE));
        result.put("song", reindex("song", SQL_SONG));
        result.put("todo", reindex("todo", SQL_TODO));
        log.info("搜索索引回填完成：{}", result);
        return result;
    }

    private int reindex(String type, String sql) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
        List<SearchEvent> events = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> payload = new HashMap<>();
            Object title = row.get("title");
            if (title != null) {
                payload.put("title", String.valueOf(title));
            }
            Object content = row.get("content");
            if (content != null) {
                payload.put("content", String.valueOf(content));
            }
            events.add(SearchEvent.builder()
                    .index(type)
                    .op(SearchOp.UPSERT)
                    .id(((Number) row.get("id")).longValue())
                    .payload(payload)
                    .occurredAt(toEpochMillis(row.get("create_time")))
                    .build());
        }
        // 一次性批量写入（ES 实现走 _bulk，避免 N 次 HTTP 往返）
        searchIndexer.applyBatch(events);
        return rows.size();
    }

    private static long toEpochMillis(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().toEpochMilli();
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        return System.currentTimeMillis();
    }
}