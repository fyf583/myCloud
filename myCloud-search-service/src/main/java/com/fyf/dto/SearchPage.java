package com.fyf.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 分页搜索结果 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchPage {

    private long total;

    private int page;

    private int size;

    private List<SearchHit> list;
}