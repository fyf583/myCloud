package com.fyf.controller;

import com.fyf.dto.CursorPage;
import com.fyf.dto.MessageDTO;
import com.fyf.dto.NoticeDTO;
import com.fyf.result.CursorPageResult;
import com.fyf.result.Result;
import com.fyf.service.MessageService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Slf4j
@RequestMapping("/message")
public class MessageController {
    @Resource
    private MessageService messageService;

    @GetMapping
    public Result<CursorPageResult<MessageDTO>> messageList(CursorPage cursorPage) {
        CursorPageResult<MessageDTO> pageResult = messageService.messageList(cursorPage);
        return Result.success(pageResult);
    }

    @PostMapping
    public Result<Void> sendMessage(@RequestBody MessageDTO messageDTO) {
        messageService.sendMessage(messageDTO);
        return Result.success();
    }

    @PostMapping("/{messageId}")
    public Result<Void> deleteMessage(@PathVariable("messageId") Long messageId) {
        messageService.deleteMessage(messageId);
        return Result.success();
    }

    /** 顶栏公告（Redis）：从未设置过时 data 为 null，前端回落到 config 默认值 */
    @GetMapping("/notice")
    public Result<List<String>> getNotice() {
        return Result.success(messageService.getNotice());
    }

    /** 顶栏公告（Redis）：整体覆盖，最多 3 条、每条 ≤200 字 */
    @PostMapping("/notice")
    public Result<Void> saveNotice(@RequestBody NoticeDTO noticeDTO) {
        messageService.saveNotice(noticeDTO == null ? null : noticeDTO.getItems());
        return Result.success();
    }
}
