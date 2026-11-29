package com.fyf.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 歌单分组（按导入时间的年月分组），前端直接按组的顺序渲染
 */
@Data
public class SongGroupDTO {
    /** 年月标识，如 2026-11 */
    private String yearMonth;

    private Integer year;

    private Integer month;

    /** 展示用标题，如「2026 年 11 月」 */
    private String label;

    /** 该月歌曲数 */
    private Integer count;

    private List<SongDTO> songs = new ArrayList<>();
}
