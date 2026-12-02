package com.fyf.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 搜索请求参数。
 * <p>
 * {@code q} 必填（Controller 校验）；{@code type} 为空表示全部模块；
 * {@code page} 从 1 开始，{@code size} 上限 20（与列表接口一致）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchQuery {

    /**
     * ES 默认 max_result_window = 10000：{@code from + size} 超过它 会直接 400。
     * 超过时我们提前拦截并给出友好提示，而不是把 ES 的原始错误抛给前端。
     */
    public static final int MAX_OFFSET = 10000;

    private String q;

    /** note / diary / message / album / song / todo / file，可空 */
    private String type;

    @Builder.Default
    private int page = 1;

    @Builder.Default
    private int size = 10;

    public int normalizedPage() {
        return Math.max(page, 1);
    }

    public int normalizedSize() {
        return size <= 0 ? 10 : Math.min(size, 20);
    }

    /** 跳过的文档数（ES 的 from） */
    public int offset() {
        return (normalizedPage() - 1) * normalizedSize();
    }

    /** from + size 是否会超过 max_result_window */
    public boolean isTooDeep() {
        return offset() + normalizedSize() > MAX_OFFSET;
    }
}