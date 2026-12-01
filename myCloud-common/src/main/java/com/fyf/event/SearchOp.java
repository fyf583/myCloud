package com.fyf.event;

/**
 * 搜索事件的操作类型。
 */
public enum SearchOp {

    /** 新增或更新：消费者按 id 幂等写入索引 */
    UPSERT,

    /** 删除：消费者按 id 删除索引文档 */
    DELETE
}
