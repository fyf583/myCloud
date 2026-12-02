package com.fyf.service.impl;

import com.fyf.dto.CursorPage;
import com.fyf.dto.TodoDTO;
import com.fyf.entity.Todo;
import com.fyf.enums.TodoStatusEnum;
import com.fyf.event.SearchEventPublisher;
import com.fyf.exception.TodoException;
import com.fyf.mapper.TodoMapper;
import com.fyf.result.CursorPageResult;
import com.fyf.service.TodoService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TodoServiceImpl implements TodoService {

    /** 每页最大条数 */
    private static final int MAX_PAGE_SIZE = 20;

    /** 待做内容最大长度（与 todo.content 一致） */
    private static final int MAX_CONTENT_LENGTH = 200;

    @Resource
    private TodoMapper todoMapper;

    @Resource
    private SearchEventPublisher searchEventPublisher;

    /** 搜索事件里的索引名 */
    private static final String EVENT_INDEX = "todo";

    /**
     * 日程列表：游标分页（create_time desc, id desc），status 可选 0/1
     */
    @Override
    public CursorPageResult<TodoDTO> todoList(CursorPage cursorPage, Integer status) {
        CursorPage page = cursorPage == null ? new CursorPage() : cursorPage;
        int pageSize = resolvePageSize(page);
        // 只有 0/1 是合法的“可见状态”，其它值（含 2 已删除）按“全部”处理
        Integer statusFilter = TodoStatusEnum.isVisible(status) ? status : null;

        List<TodoDTO> list = todoMapper.getTodos(pageSize + 1, page.getCursorId(), page.getCursorTime(),
                statusFilter, TodoStatusEnum.DELETE.getCode());

        boolean hasMore = list.size() > pageSize;
        if (hasMore) {
            list.remove(list.size() - 1);
        }

        CursorPageResult<TodoDTO> result = new CursorPageResult<>();
        result.setHasMore(hasMore);
        result.setList(list);
        if (!list.isEmpty()) {
            TodoDTO last = list.get(list.size() - 1);
            result.setNextCursorId(last.getId());
            result.setNextCursorTime(last.getCreateTime());
        }
        return result;
    }

    /**
     * 新建日程：status/createTime 由服务端填充
     */
    @Override
    public void createTodo(TodoDTO todoDTO) {
        String content = validateContent(todoDTO == null ? null : todoDTO.getContent());

        Todo todo = new Todo();
        todo.setContent(content);
        todo.setStatus(TodoStatusEnum.UNDONE.getCode());

        if (todoMapper.insertTodo(todo) != 1) {
            throw new TodoException("新建日程失败");
        }
        publishUpsert(todo.getId(), todo.getContent());
    }

    /**
     * 修改日程：只改内容，状态统一走 /todo/done
     */
    @Override
    public void updateTodo(Long todoId, TodoDTO todoDTO) {
        String content = validateContent(todoDTO == null ? null : todoDTO.getContent());
        getExisting(todoId);

        Todo todo = new Todo();
        todo.setId(todoId);
        todo.setContent(content);

        if (todoMapper.updateTodoContent(todo, TodoStatusEnum.DELETE.getCode()) != 1) {
            throw new TodoException("修改日程失败");
        }
        publishUpsert(todoId, content);
    }

    /**
     * 完成日程
     */
    @Override
    public void markDone(Long todoId) {
        Todo todo = new Todo();
        todo.setId(todoId);
        todo.setStatus(TodoStatusEnum.DONE.getCode());

        if (todoMapper.updateTodoStatus(todo, TodoStatusEnum.DELETE.getCode()) != 1) {
            throw new TodoException("日程不存在或已删除");
        }
    }

    /**
     * 撤销完成：把已完成日程改回未完成（status 1 → 0），重复调用幂等
     */
    @Override
    public void undoTodo(Long todoId) {
        Todo todo = new Todo();
        todo.setId(todoId);
        todo.setStatus(TodoStatusEnum.UNDONE.getCode());

        if (todoMapper.updateTodoStatus(todo, TodoStatusEnum.DELETE.getCode()) != 1) {
            throw new TodoException("日程不存在或已删除");
        }
    }

    /**
     * 删除日程（软删除：status 置为已删除）
     */
    @Override
    public void deleteTodo(Long todoId) {
        Todo todo = new Todo();
        todo.setId(todoId);
        todo.setStatus(TodoStatusEnum.DELETE.getCode());

        if (todoMapper.updateTodoStatus(todo, TodoStatusEnum.DELETE.getCode()) != 1) {
            throw new TodoException("日程不存在或已删除");
        }
        searchEventPublisher.delete(EVENT_INDEX, todoId);
    }

    /** 发搜索事件（新建/改内容）；单纯切换完成状态不影响可搜内容，不发事件 */
    private void publishUpsert(Long todoId, String content) {
        if (todoId == null || content == null || content.isBlank()) {
            return;
        }
        searchEventPublisher.upsert(EVENT_INDEX, todoId, java.util.Map.of("content", content));
    }

    /** 校验并在日程不存在/已删除时抛异常 */
    private TodoDTO getExisting(Long todoId) {
        TodoDTO todo = todoMapper.getTodoById(todoId, TodoStatusEnum.DELETE.getCode());
        if (todo == null) {
            throw new TodoException("日程不存在或已删除");
        }
        return todo;
    }

    /** 内容校验：非空 + 长度上限 */
    private String validateContent(String content) {
        if (content == null || content.isBlank()) {
            throw new TodoException("待做内容不能为空");
        }
        String trimmed = content.trim();
        if (trimmed.length() > MAX_CONTENT_LENGTH) {
            throw new TodoException("待做内容不能超过 " + MAX_CONTENT_LENGTH + " 个字符");
        }
        return trimmed;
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
