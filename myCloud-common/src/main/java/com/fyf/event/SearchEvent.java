package com.fyf.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

/**
 * 搜索事件：业务服务在写操作成功后发出，search-service 消费后写入索引
 * （当前实现是内存缓冲，接 Elasticsearch 时只需替换 {@code SearchIndexer} 的实现）。
 * <p>
 * 用 {@code occurredAt}（epoch 毫秒）而不是 LocalDateTime，避免跨服务序列化时的时区/格式问题。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 索引名，目前规划：note / diary / message / album / song */
    private String index;

    /** 操作类型 */
    private SearchOp op;

    /** 业务主键 */
    private Long id;

    /** 需要建索引的字段（如 note 的 content、typeId），DELETE 时可为空 */
    private Map<String, Object> payload;

    /** 事件产生时间（epoch 毫秒） */
    private long occurredAt;
}
