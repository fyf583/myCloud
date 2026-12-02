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
}