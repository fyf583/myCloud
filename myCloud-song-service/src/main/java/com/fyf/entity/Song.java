package com.fyf.entity;

import com.fyf.annotation.AutoFill;
import com.fyf.enums.OperateType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 歌曲实体（对应表 song）
 * 说明：歌单只记录 序号 / 歌名 / 歌手 / 导入时间，不保存音频文件，也不提供播放。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Song {
    private Long id;

    private Long userId;

    /** 序号（由程序统计，每个用户从 1 递增） */
    private Integer sortNo;

    /** 歌曲名称 */
    private String songName;

    /** 歌手 */
    private String singer;

    /** 封面：图片链接或小尺寸 data URL，null 表示不显示 */
    private String cover;

    /** 1 正常、2 已删除 */
    private Integer status;

    /** 导入时间（列表按它的年月分组） */
    @AutoFill(value = OperateType.INSERT)
    private LocalDateTime createTime;

    @AutoFill(value = OperateType.UPDATE)
    private LocalDateTime updateTime;
}

