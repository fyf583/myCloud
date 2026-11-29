package com.fyf.mapper;

import com.fyf.dto.SongDTO;
import com.fyf.entity.Song;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface SongMapper {

    /** 查询某个用户的全部歌曲（按导入时间倒序、组内按序号升序），由 Service 按年月分组 */
    List<SongDTO> getSongs(@Param("userId") Long userId,
                           @Param("status") Integer status);

    /** 添加一首歌（单条，走 AutoFill 切面填导入时间） */
    Integer insertSong(Song song);

    /** 批量导入（一次插入多行，导入时间由 Service 统一设置） */
    Integer insertBatch(@Param("list") List<Song> list);

    /** 修改 / 软删除歌曲（带 userId，防止越权） */
    Integer updateSong(@Param("song") Song song, @Param("userId") Long userId);
}
