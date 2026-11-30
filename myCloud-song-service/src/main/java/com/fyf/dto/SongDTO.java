package com.fyf.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 歌曲返回给前端的视图对象
 * 说明：序号直接用 id，不再单独返回 sortNo。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SongDTO {
    private Long id;

    /** 歌曲名称 */
    private String songName;

    /** 歌手 */
    private String singer;

    /** 导入时间 */
    private LocalDateTime createTime;
}

