package com.fyf.dto;

import lombok.Data;

/**
 * 新增歌曲 / 批量导入用的请求对象
 * 说明：歌单不保存音频地址，只有 序号 + 歌名 + 歌手，导入时间由服务端生成。
 */
@Data
public class SongSaveDTO {
    /** 序号：手动添加可不传（自动取当前序号 +1）；图片批量导入时用识别出来的序号 */
    private Integer sortNo;

    /** 歌曲名称（必填） */
    private String songName;

    /** 歌手（可空） */
    private String singer;
}
