package com.fyf.mapper;

import com.fyf.dto.SongDTO;
import com.fyf.entity.Song;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface SongMapper {

    /** 查询全部歌曲（按导入时间倒序、组内按序号升序），由 Service 按年月分组 */
    List<SongDTO> getSongs(@Param("status") Integer status);

    /** 添加一首歌（单条，走 AutoFill 切面填导入时间） */
    Integer insertSong(Song song);

    /** 批量导入（一次插入多行，导入时间由 Service 统一设置） */
    Integer insertBatch(@Param("list") List<Song> list);

    /** 修改 / 软删除歌曲 */
    Integer updateSong(@Param("song") Song song);

    /**
     * 编辑歌曲信息（歌名 / 歌手）。
     * <p>与 {@link #updateSong} 的区别：这里的字段是显式赋值，
     * 所以 singer 传 null 时会把库里的歌手清空（动态 SQL 做不到这一点）。
     * 只更新 {@code status = 1} 的记录，返回受影响行数供 Service 判断歌曲是否存在。
     */
    Integer updateSongInfo(@Param("song") Song song);
}
