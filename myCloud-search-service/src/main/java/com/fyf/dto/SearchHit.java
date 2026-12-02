package com.fyf.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单条搜索结果。
 * <p>
 * {@code snippet} 是已经过 HTML 转义、并用 {@code <em>} 包裹命中词的片段，
 * 前端可直接 innerHTML 渲染（不会执行原始内容里的脚本）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchHit {

    /** 来源模块 */
    private String type;

    /** 业务主键，前端用它跳到对应页面 */
    private Long bizId;

    /** 标题（可空） */
    private String title;

    /** 高亮片段 */
    private String snippet;

    /** 相关度（内存实现为命中次数，ES 为 _score） */
    private Double score;
}