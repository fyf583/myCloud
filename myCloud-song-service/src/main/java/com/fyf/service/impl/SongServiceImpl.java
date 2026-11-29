package com.fyf.service.impl;

import com.fyf.dto.SongDTO;
import com.fyf.dto.SongGroupDTO;
import com.fyf.dto.SongSaveDTO;
import com.fyf.entity.Song;
import com.fyf.enums.SongStatusEnum;
import com.fyf.exception.LoginException;
import com.fyf.exception.SongException;
import com.fyf.mapper.SongMapper;
import com.fyf.service.SongService;
import com.fyf.util.UserContext;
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
 * 只记录歌曲信息（序号 / 歌名 / 歌手 / 导入时间），不保存音频文件，也不提供播放。
 * 列表按导入时间的年月分组：年月倒序，组内按序号升序。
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

    /** 封面最大字符数：前端会把本地图片压到 96px（约 5KB base64），这里给足余量 */
    private static final int MAX_COVER_LENGTH = 50000;

    @Resource
    private SongMapper songMapper;

    @Override
    public List<SongGroupDTO> songGroups() {
        Long userId = currentUserId();
        List<SongDTO> songs = songMapper.getSongs(userId, SongStatusEnum.NORMAL.getCode());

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
        Long userId = currentUserId();
        if (songSaveDTO == null) {
            throw new SongException("歌曲信息不能为空");
        }
        // 序号由服务端统计：取当前最大序号 +1
        Song song = buildSong(userId, songSaveDTO, nextSortNo(userId));
        if (songMapper.insertSong(song) != 1) {
            throw new SongException("添加歌曲失败");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchImport(List<SongSaveDTO> songs) {
        Long userId = currentUserId();
        if (songs == null || songs.isEmpty()) {
            throw new SongException("没有可导入的歌曲");
        }
        if (songs.size() > MAX_BATCH_SIZE) {
            throw new SongException("单次最多导入 " + MAX_BATCH_SIZE + " 首，请分批导入");
        }

        // 同一批共用一个导入时间，保证年月分组一致
        LocalDateTime importTime = LocalDateTime.now();
        List<Song> rows = new ArrayList<>();
        // 序号统一由服务端统计：从「当前最大序号 +1」开始，按导入顺序连续递增
        int nextNo = nextSortNo(userId);
        for (SongSaveDTO dto : songs) {
            // 识别结果里可能有空行，跳过而不是整批失败
            if (dto == null || dto.getSongName() == null || dto.getSongName().isBlank()) {
                continue;
            }
            Song song = buildSong(userId, dto, nextNo++);
            // 批量插入不经过 AutoFill 切面（参数是 List），导入时间在这里统一赋值
            song.setCreateTime(importTime);
            rows.add(song);
        }
        if (rows.isEmpty()) {
            throw new SongException("没有解析到有效的歌曲名称");
        }

        songMapper.insertBatch(rows);
        log.info("用户 {} 批量导入 {} 首歌曲", userId, rows.size());
        return rows.size();
    }

    @Override
    public void deleteSong(Long songId) {
        Long userId = currentUserId();
        Song song = new Song();
        song.setId(songId);
        song.setStatus(SongStatusEnum.DELETE.getCode());

        if (songMapper.updateSong(song, userId) != 1) {
            throw new SongException("歌曲不存在或已删除");
        }
    }

    /* ---------------- 内部方法 ---------------- */

    private Song buildSong(Long userId, SongSaveDTO dto, int sortNo) {
        Song song = new Song();
        song.setUserId(userId);
        song.setSortNo(sortNo);
        song.setSongName(validateSongName(dto.getSongName()));
        song.setSinger(resolveSinger(dto.getSinger()));
        song.setCover(resolveCover(dto.getCover()));
        song.setStatus(SongStatusEnum.NORMAL.getCode());
        return song;
    }

    /** 手动添加 / 批量导入时，新歌接在已有序号后面 */
    private int nextSortNo(Long userId) {
        int max = 0;
        for (SongDTO song : songMapper.getSongs(userId, SongStatusEnum.NORMAL.getCode())) {
            if (song.getSortNo() != null && song.getSortNo() > max) {
                max = song.getSortNo();
            }
        }
        return max + 1;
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

    /**
     * 封面：可为空（null 表示不显示，前端留空白）；
     * 允许 http(s) 图片链接，或前端压缩后的小图 data URL
     */
    private String resolveCover(String cover) {
        if (cover == null || cover.isBlank()) {
            return null;
        }
        String trimmed = cover.trim();
        if (trimmed.length() > MAX_COVER_LENGTH) {
            throw new SongException("封面图片太大，请换一张小一些的图片");
        }
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        boolean isUrl = lower.startsWith("http://") || lower.startsWith("https://");
        boolean isDataUrl = lower.startsWith("data:image/");
        if (!isUrl && !isDataUrl) {
            throw new SongException("封面只支持图片链接或上传的图片");
        }
        return trimmed;
    }

    /** 取当前登录用户（由网关 X-User-Id 透传），未登录抛异常 */
    private Long currentUserId() {
        Long userId = UserContext.getCurrentUserId();
        if (userId == null) {
            throw new LoginException("请先登录");
        }
        return userId;
    }
}
