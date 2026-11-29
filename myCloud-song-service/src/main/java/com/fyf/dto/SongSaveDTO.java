package com.fyf.dto;

import lombok.Data;

/**
 * 新增歌曲 / 批量导入用的请求对象
 * 说明：歌单不保存音频地址；序号由服务端自动统计，前端不用传。
 */
@Data
public class SongSaveDTO {
    /** 歌曲名称（必填） */
    private String songName;

    /** 歌手（可空） */
    private String singer;

    /** 封面：图片链接（http/https）或前端压缩后的小图 data URL；不传表示没有封面 */
    private String cover;
}
