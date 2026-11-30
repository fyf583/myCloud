package com.fyf.service;

import com.fyf.dto.CursorPage;
import com.fyf.dto.MessageDTO;
import com.fyf.result.CursorPageResult;

import java.util.List;

public interface MessageService {
    CursorPageResult<MessageDTO> messageList(CursorPage cursorPage);

    void sendMessage(MessageDTO messageDTO);

    void deleteMessage(Long messageId);

    /** 顶栏公告：Redis 里没有时返回 null（前端用 config 默认值），显式清空返回空数组 */
    List<String> getNotice();

    /** 顶栏公告：整体覆盖，最多 3 条、每条 ≤200 字 */
    void saveNotice(List<String> items);
}
