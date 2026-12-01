package com.fyf.service.impl;

import com.fyf.dto.CursorPage;
import com.fyf.dto.NoteDTO;
import com.fyf.dto.NoteGroupDTO;
import com.fyf.entity.Note;
import com.fyf.entity.NoteGroup;
import com.fyf.enums.NoteStatusEnum;
import com.fyf.event.SearchEventPublisher;
import com.fyf.exception.NoteException;
import com.fyf.mapper.NoteMapper;
import com.fyf.result.CursorPageResult;
import com.fyf.service.NoteService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class NoteServiceImpl implements NoteService {

    /** 每页最大条数 */
    private static final int MAX_PAGE_SIZE = 20;

    /** 搜索事件里的索引名 */
    private static final String EVENT_INDEX = "note";

    @Resource
    private NoteMapper noteMapper;

    @Resource
    private SearchEventPublisher searchEventPublisher;

    /**
     * 笔记缩略：游标分页（create_time desc, id desc）
     */
    @Override
    public CursorPageResult<NoteDTO> noteList(CursorPage cursorPage, Long typeId) {
        CursorPage page = cursorPage == null ? new CursorPage() : cursorPage;
        int pageSize = resolvePageSize(page);

        List<NoteDTO> list = noteMapper.getNotes(pageSize + 1, page.getCursorId(), page.getCursorTime(),
                typeId, NoteStatusEnum.NORMAL.getCode());

        boolean hasMore = list.size() > pageSize;
        if (hasMore) {
            list.remove(list.size() - 1);
        }

        CursorPageResult<NoteDTO> result = new CursorPageResult<>();
        result.setHasMore(hasMore);
        result.setList(list);
        if (!list.isEmpty()) {
            NoteDTO last = list.get(list.size() - 1);
            result.setNextCursorId(last.getId());
            result.setNextCursorTime(last.getCreateTime());
        }
        return result;
    }

    /**
     * 查看笔记
     */
    @Override
    public NoteDTO getNote(Long noteId) {
        NoteDTO note = noteMapper.getNoteById(noteId, NoteStatusEnum.NORMAL.getCode());
        if (note == null) {
            throw new NoteException("笔记不存在");
        }
        return note;
    }

    /**
     * 新建笔记：status/createTime 由服务端填充
     */
    @Override
    public void createNote(NoteDTO noteDTO) {
        if (noteDTO == null || noteDTO.getNote() == null || noteDTO.getNote().isBlank()) {
            throw new NoteException("笔记内容不能为空");
        }

        Note note = new Note();
        note.setNote(noteDTO.getNote().trim());
        note.setTypeId(noteDTO.getTypeId());
        note.setStatus(NoteStatusEnum.NORMAL.getCode());

        if (noteMapper.insertNote(note) != 1) {
            throw new NoteException("新建笔记失败");
        }
        // 插入后 id 由 useGeneratedKeys 回填，这里才有 id 可发事件
        publishUpsert(note.getId(), note.getNote(), note.getTypeId());
    }

    /**
     * 修改笔记内容
     */
    @Override
    public void updateNote(Long noteId, NoteDTO noteDTO) {
        if (noteDTO == null || noteDTO.getNote() == null || noteDTO.getNote().isBlank()) {
            throw new NoteException("笔记内容不能为空");
        }
        if (noteMapper.getNoteById(noteId, NoteStatusEnum.NORMAL.getCode()) == null) {
            throw new NoteException("笔记不存在");
        }

        Note note = new Note();
        note.setId(noteId);
        note.setNote(noteDTO.getNote().trim());

        if (noteMapper.updateNote(note) != 1) {
            throw new NoteException("修改笔记失败");
        }
        publishUpsert(noteId, note.getNote(), null);
    }

    /**
     * 笔记分组：typeId 为空表示移出分组
     */
    @Override
    public void moveToGroup(Long noteId, Long typeId) {
        if (noteMapper.getNoteById(noteId, NoteStatusEnum.NORMAL.getCode()) == null) {
            throw new NoteException("笔记不存在");
        }
        if (noteMapper.updateNoteGroup(noteId, typeId, LocalDateTime.now()) != 1) {
            throw new NoteException("笔记分组失败");
        }
        publishUpsert(noteId, null, typeId);
    }

    /**
     * 删除笔记（软删除：status 置为已删除）
     */
    @Override
    public void deleteNote(Long noteId) {
        Note note = new Note();
        note.setId(noteId);
        note.setStatus(NoteStatusEnum.DELETE.getCode());

        if (noteMapper.updateNote(note) != 1) {
            throw new NoteException("删除笔记失败");
        }
        searchEventPublisher.delete(EVENT_INDEX, noteId);
    }

    /**
     * 新建分组
     */
    @Override
    public void createGroup(NoteGroupDTO groupDTO) {
        if (groupDTO == null || groupDTO.getGroupName() == null || groupDTO.getGroupName().isBlank()) {
            throw new NoteException("分组名称不能为空");
        }

        NoteGroup group = new NoteGroup();
        group.setGroupName(groupDTO.getGroupName().trim());
        group.setStatus(NoteStatusEnum.NORMAL.getCode());

        if (noteMapper.insertGroup(group) != 1) {
            throw new NoteException("新建分组失败");
        }
    }

    /**
     * 分组列表：游标分页
     */
    @Override
    public CursorPageResult<NoteGroupDTO> groupList(CursorPage cursorPage) {
        CursorPage page = cursorPage == null ? new CursorPage() : cursorPage;
        int pageSize = resolvePageSize(page);

        List<NoteGroupDTO> list = noteMapper.getGroups(pageSize + 1, page.getCursorId(), page.getCursorTime(),
                NoteStatusEnum.NORMAL.getCode());

        boolean hasMore = list.size() > pageSize;
        if (hasMore) {
            list.remove(list.size() - 1);
        }

        CursorPageResult<NoteGroupDTO> result = new CursorPageResult<>();
        result.setHasMore(hasMore);
        result.setList(list);
        if (!list.isEmpty()) {
            NoteGroupDTO last = list.get(list.size() - 1);
            result.setNextCursorId(last.getId());
            result.setNextCursorTime(last.getCreateTime());
        }
        return result;
    }

    /** 发搜索事件：内容/分组为空时只带非空字段（消费者按 id 幂等更新） */
    private void publishUpsert(Long noteId, String content, Long typeId) {
        Map<String, Object> payload = new HashMap<>();
        if (content != null) {
            payload.put("content", content);
        }
        if (typeId != null) {
            payload.put("typeId", typeId);
        }
        searchEventPublisher.upsert(EVENT_INDEX, noteId, payload);
    }

    /** pageSize 兜底：空/非正数/超上限都按 20 处理 */
    private int resolvePageSize(CursorPage page) {
        Integer pageSize = page.getPageSize();
        if (pageSize == null || pageSize <= 0 || pageSize > MAX_PAGE_SIZE) {
            return MAX_PAGE_SIZE;
        }
        return pageSize;
    }
}
