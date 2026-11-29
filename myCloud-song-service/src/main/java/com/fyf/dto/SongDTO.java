package com.fyf.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 歌曲返回给前端的视图对象
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SongDTO {
    private Long id;

    /** 序号（程序自动统计） */
    private Integer sortNo;

    /** 歌曲名称 */
    private String songName;

    /** 歌手 */
    private String singer;

    /** 封面：图片链接或 data URL，null 时前端显示空白 */
    private String cover;

    /** 导入时间 */
    private LocalDateTime createTime;
}

