package com.fyf.service.impl;

import com.fyf.dto.SongDTO;
import com.fyf.dto.SongGroupDTO;
import com.fyf.dto.SongSaveDTO;
import com.fyf.entity.Song;
import com.fyf.enums.SongStatusEnum;
import com.fyf.event.SearchEventPublisher;
import com.fyf.exception.SongException;
import com.fyf.mapper.SongMapper;
import com.fyf.service.SongService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 我的歌单实现
 * <p>
 * 只记录歌曲信息（歌名 / 歌手 / 导入时间），不保存音频文件，也不提供播放。
 * 序号直接用主键 id（sort_no 已废弃删除）；列表按导入时间的年月分组：年月倒序，组内按 id 升序。
 */
@Service
@Slf4j
public class SongServiceImpl implements SongService {

    /** 歌曲名称最大长度（与 song.song_name 一致） */
    private static final int MAX_SONG_NAME_LENGTH = 100;

    /** 歌手最大长度（与 song.singer 一致） */
    private static final int MAX_SINGER_LENGTH = 50;

    /** 单次批量导入上限，避免一张图识别出几千行把库写爆 */
    private static final int MAX_BATCH_SIZE = 200;

    @Resource
    private SongMapper songMapper;

    @Resource
    private SearchEventPublisher searchEventPublisher;

    /** 搜索事件里的索引名 */
    private static final String EVENT_INDEX = "song";

    @Override
    public List<SongGroupDTO> songGroups() {
        List<SongDTO> songs = songMapper.getSongs(SongStatusEnum.NORMAL.getCode());

        // getSongs 已按 create_time desc 排序，LinkedHashMap 可以保持「年月倒序」的天然顺序
        Map<String, SongGroupDTO> groups = new LinkedHashMap<>();
        for (SongDTO song : songs) {
            YearMonth yearMonth = song.getCreateTime() == null
                    ? YearMonth.now()
                    : YearMonth.from(song.getCreateTime());
            String key = yearMonth.toString();

            SongGroupDTO group = groups.get(key);
            if (group == null) {
                group = new SongGroupDTO();
                group.setYearMonth(key);
                group.setYear(yearMonth.getYear());
                group.setMonth(yearMonth.getMonthValue());
                group.setLabel(yearMonth.getYear() + " 年 " + yearMonth.getMonthValue() + " 月");
                group.setCount(0);
                groups.put(key, group);
            }
            group.getSongs().add(song);
            group.setCount(group.getCount() + 1);
        }
        return new ArrayList<>(groups.values());
    }

    @Override
    public void addSong(SongSaveDTO songSaveDTO) {
        if (songSaveDTO == null) {
            throw new SongException("歌曲信息不能为空");
        }
        Song song = buildSong(songSaveDTO);
        if (songMapper.insertSong(song) != 1) {
            throw new SongException("添加歌曲失败");
        }
        publishUpsert(song.getId(), song.getSongName(), song.getSinger());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchImport(List<SongSaveDTO> songs) {
        if (songs == null || songs.isEmpty()) {
            throw new SongException("没有可导入的歌曲");
        }
        if (songs.size() > MAX_BATCH_SIZE) {
            throw new SongException("单次最多导入 " + MAX_BATCH_SIZE + " 首，请分批导入");
        }

        // 同一批共用一个导入时间，保证年月分组一致
        LocalDateTime importTime = LocalDateTime.now();
        List<Song> rows = new ArrayList<>();
        for (SongSaveDTO dto : songs) {
            // 识别结果里可能有空行，跳过而不是整批失败
            if (dto == null || dto.getSongName() == null || dto.getSongName().isBlank()) {
                continue;
            }
            Song song = buildSong(dto);
            // 批量插入不经过 AutoFill 切面（参数是 List），导入时间在这里统一赋值
            song.setCreateTime(importTime);
            rows.add(song);
        }
        if (rows.isEmpty()) {
            throw new SongException("没有解析到有效的歌曲名称");
        }

        songMapper.insertBatch(rows);
        log.info("批量导入 {} 首歌曲", rows.size());
        // 事务内只登记，提交后才真正发送（SearchEventPublisher 会注册 afterCommit）
        rows.forEach(song -> publishUpsert(song.getId(), song.getSongName(), song.getSinger()));
        return rows.size();
    }

    @Override
    public void updateSong(Long songId, SongSaveDTO songSaveDTO) {
        if (songId == null) {
            throw new SongException("歌曲 id 不能为空");
        }
        if (songSaveDTO == null) {
            throw new SongException("歌曲信息不能为空");
        }

        Song song = new Song();
        song.setId(songId);
        song.setSongName(validateSongName(songSaveDTO.getSongName()));
        // 歌手允许清空：resolveSinger 对空串返回 null，updateSongInfo 会把 singer 写成 NULL
        song.setSinger(resolveSinger(songSaveDTO.getSinger()));
        // 只更新未删除的记录：where 里带 status，更新不到说明歌曲不存在或已删除
        song.setStatus(SongStatusEnum.NORMAL.getCode());

        if (songMapper.updateSongInfo(song) != 1) {
            throw new SongException("歌曲不存在或已删除");
        }
        // 歌名 / 歌手变了，同步刷新搜索索引
        publishUpsert(songId, song.getSongName(), song.getSinger());
    }

    @Override
    public void deleteSong(Long songId) {
        Song song = new Song();
        song.setId(songId);
        song.setStatus(SongStatusEnum.DELETE.getCode());

        if (songMapper.updateSong(song) != 1) {
            throw new SongException("歌曲不存在或已删除");
        }
        searchEventPublisher.delete(EVENT_INDEX, songId);
    }

    /* ---------------- 内部方法 ---------------- */

    /** 发搜索事件：标题=歌名，正文=歌手（方便按歌手搜） */
    private void publishUpsert(Long songId, String songName, String singer) {
        if (songId == null) {
            return;
        }
        java.util.Map<String, Object> payload = new java.util.HashMap<>();
        if (songName != null && !songName.isBlank()) {
            payload.put("title", songName);
        }
        if (singer != null && !singer.isBlank()) {
            payload.put("content", singer);
        }
        searchEventPublisher.upsert(EVENT_INDEX, songId, payload);
    }

    private Song buildSong(SongSaveDTO dto) {
        Song song = new Song();
        song.setSongName(validateSongName(dto.getSongName()));
        song.setSinger(resolveSinger(dto.getSinger()));
        song.setStatus(SongStatusEnum.NORMAL.getCode());
        return song;
    }

    /** 歌曲名校验 */
    private String validateSongName(String songName) {
        if (songName == null || songName.isBlank()) {
            throw new SongException("歌曲名称不能为空");
        }
        String trimmed = songName.trim();
        if (trimmed.length() > MAX_SONG_NAME_LENGTH) {
            throw new SongException("歌曲名称不能超过 " + MAX_SONG_NAME_LENGTH + " 个字符");
        }
        return trimmed;
    }

    /** 歌手：可空，超长报错 */
    private String resolveSinger(String singer) {
        if (singer == null || singer.isBlank()) {
            return null;
        }
        String trimmed = singer.trim();
        if (trimmed.length() > MAX_SINGER_LENGTH) {
            throw new SongException("歌手名称不能超过 " + MAX_SINGER_LENGTH + " 个字符");
        }
        return trimmed;
    }

}
