package com.fyf.index;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

/**
 * 搜索文档：所有模块共用一个索引 {@code mycloud_search}，用 {@code type} 区分来源。
 * <p>
 * 用「type:bizId」做文档 id，天然幂等：
 * <ul>
 *   <li>同一条笔记被多次 UPSERT 只会覆盖同一个文档</li>
 *   <li>DELETE 事件直接按键删除，不需要先查</li>
 * </ul>
 * 中文分词用 IK：写入用 {@code ik_max_word}（细粒度），查询用 {@code ik_smart}（粗粒度，避免切太碎影响召回）。
 * <b>依赖</b>：ES 必须安装与版本一致的 analysis-ik 插件（当前 8.13.4），否则索引创建会失败。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(indexName = "mycloud_search")
public class SearchDocument {

    /** 文档主键：type:bizId，例如 note:4 */
    @Id
    private String id;

    /** 来源模块：note / diary / message / album / song / todo / file */
    @Field(type = FieldType.Keyword)
    private String type;

    /** 业务主键 */
    @Field(type = FieldType.Long)
    private Long bizId;

    /** 标题（歌名、文件名、相册名等；笔记/日记可为空） */
    @Field(type = FieldType.Text, analyzer = "ik_max_word", searchAnalyzer = "ik_smart")
    private String title;

    /** 正文内容 */
    @Field(type = FieldType.Text, analyzer = "ik_max_word", searchAnalyzer = "ik_smart")
    private String content;

    /** 事件产生时间（epoch 毫秒），用于默认排序 */
    @Field(type = FieldType.Long)
    private Long occurredAt;

    public static String docId(String type, Long bizId) {
        return type + ":" + bizId;
    }
}