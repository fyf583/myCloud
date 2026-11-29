package com.fyf.dto;

import lombok.Data;

/**
 * 新增歌曲 / 批量导入用的请求对象
 * 说明：歌单不保存音频、不存封面；序号由服务端自动统计，前端不用传。
 */
@Data
public class SongSaveDTO {
    /** 歌曲名称（必填） */
    private String songName;

    /** 歌手（可空） */
    private String singer;
}
