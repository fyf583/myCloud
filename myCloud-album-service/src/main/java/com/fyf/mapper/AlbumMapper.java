package com.fyf.mapper;

import com.fyf.dto.AlbumDTO;
import com.fyf.entity.Album;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AlbumMapper {

    /** 游标分页查询照片 */
    List<AlbumDTO> getAlbums(@Param("pageSize") Integer pageSize,
                             @Param("cursorId") Long cursorId,
                             @Param("cursorTime") LocalDateTime cursorTime,
                             @Param("status") Integer status);

    /** 查询单张照片 */
    AlbumDTO getAlbumById(@Param("id") Long id,
                          @Param("status") Integer status);

    /** 新增照片记录 */
    Integer insertAlbum(Album album);

    /** 修改 / 软删除照片 */
    Integer updateAlbum(@Param("album") Album album);
}
