package com.fyf.service;

import com.fyf.dto.SongGroupDTO;
import com.fyf.dto.SongSaveDTO;

import java.util.List;

/**
 * 我的歌单：只记录 序号 / 歌名 / 歌手 / 导入时间，不涉及音频文件与播放
 */
public interface SongService {

    /** 歌单（按导入时间的年月分组，年月倒序，组内按序号升序） */
    List<SongGroupDTO> songGroups();

    /** 手动添加一首歌 */
    void addSong(SongSaveDTO songSaveDTO);

    /** 批量导入（图片识别结果 / 粘贴的文本），返回实际插入条数 */
    int batchImport(List<SongSaveDTO> songs);

    /** 删除歌曲（软删除） */
    void deleteSong(Long songId);
}
