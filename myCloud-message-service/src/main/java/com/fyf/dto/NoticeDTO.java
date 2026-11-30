package com.fyf.dto;

import lombok.Data;

import java.util.List;

/**
 * 顶栏公告保存请求：一次性覆盖全部公告（最多 3 条，每条 ≤200 字）
 */
@Data
public class NoticeDTO {
    private List<String> items;
}
