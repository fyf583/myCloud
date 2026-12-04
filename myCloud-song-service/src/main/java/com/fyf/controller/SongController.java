package com.fyf.controller;

import com.fyf.dto.SongGroupDTO;
import com.fyf.dto.SongSaveDTO;
import com.fyf.result.Result;
import com.fyf.service.SongService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 我的歌单模块（对应 myCloud.md 第 8 章）
 * <pre>
 * GET  /song              歌单（按导入时间的年月分组）
 * POST /song              手动添加一首歌
 * POST /song/batch        批量导入（图片识别结果 / 粘贴文本），返回实际导入条数
 * POST /song/{songId}     编辑歌曲（歌名 / 歌手，歌手可清空）
 * POST /song/rm/{songId}  删除歌曲（软删除）
 * </pre>
 * 说明：歌单只记录 序号 / 歌名 / 歌手 / 导入时间，不保存音频文件，也不提供播放接口。
 */
@RestController
@Slf4j
@RequestMapping("/song")
public class SongController {

    @Resource
    private SongService songService;

    /** 歌单：按年月分组（年月倒序，组内按序号升序） */
    @GetMapping
    public Result<List<SongGroupDTO>> songGroups() {
        return Result.success(songService.songGroups());
    }

    /** 手动添加歌曲 */
    @PostMapping
    public Result<Void> addSong(@RequestBody SongSaveDTO songSaveDTO) {
        songService.addSong(songSaveDTO);
        return Result.success();
    }

    /** 批量导入歌曲（前端把图片识别 / 粘贴解析的结果整理成数组后提交） */
    @PostMapping("/batch")
    public Result<Integer> batchImport(@RequestBody List<SongSaveDTO> songs) {
        return Result.success(songService.batchImport(songs));
    }

    /** 编辑歌曲（歌名 / 歌手），歌手可清空 */
    @PostMapping("/{songId}")
    public Result<Void> updateSong(@PathVariable("songId") Long songId,
                                   @RequestBody SongSaveDTO songSaveDTO) {
        songService.updateSong(songId, songSaveDTO);
        return Result.success();
    }

    /** 删除歌曲（软删除） */
    @PostMapping("/rm/{songId}")
    public Result<Void> deleteSong(@PathVariable("songId") Long songId) {
        songService.deleteSong(songId);
        return Result.success();
    }
}
