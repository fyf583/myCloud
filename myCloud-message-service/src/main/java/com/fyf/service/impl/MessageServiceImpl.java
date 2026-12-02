package com.fyf.service.impl;

import com.fyf.dto.CursorPage;
import com.fyf.dto.MessageDTO;
import com.fyf.entity.Message;
import com.fyf.enums.MessageStatusEnum;
import com.fyf.event.SearchEventPublisher;
import com.fyf.exception.MessageException;
import com.fyf.mapper.MessageMapper;
import com.fyf.result.CursorPageResult;
import com.fyf.service.MessageService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fyf.constant.RedisKeys;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 留言板：只有 内容 / 状态 / 时间，不再记录 user_id（留言板是公共的，用户端只能发留言）
 * 顶栏公告单独存 Redis（notice:list），和留言数据分开放
 */
@Slf4j
@Service
public class MessageServiceImpl implements MessageService {
    @Resource
    private MessageMapper messageMapper;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private SearchEventPublisher searchEventPublisher;

    /** 搜索事件里的索引名 */
    private static final String EVENT_INDEX = "message";

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 公告最多 3 条 */
    private static final int NOTICE_MAX = 3;

    /** 每条公告最多 200 字 */
    private static final int NOTICE_MAX_LEN = 200;

    /**
     * 滑动分页显示留言
     * @param cursorPage 游标分页参数
     * @return 分页结果（CursorPageResult）
     */
    public CursorPageResult<MessageDTO> messageList(CursorPage cursorPage) {
        Integer pageSize = cursorPage.getPageSize();
        if(pageSize == null || pageSize <=0 || pageSize > 20 ){
            pageSize = 20;
        }
        Long cursorId = cursorPage.getCursorId();
        LocalDateTime cursorTime = cursorPage.getCursorTime();

        boolean hasMore = false;
        List<MessageDTO> list = messageMapper.getMessages(pageSize + 1, cursorId, cursorTime,
                MessageStatusEnum.NORMAL.getCode());
        if(list.size()>pageSize){
            hasMore = true;
            list.remove(list.size()-1);
        }

        CursorPageResult<MessageDTO> cursorPageResult = new CursorPageResult<>();
        cursorPageResult.setHasMore(hasMore);
        cursorPageResult.setList(list);
        if(!list.isEmpty()){
            cursorPageResult.setNextCursorId(list.get(list.size()-1).getId());
            cursorPageResult.setNextCursorTime(list.get(list.size()-1).getCreateTime());
        }
        return cursorPageResult;
    }

    /**
     * 发布留言：只接收 message，status/createTime 由服务端填充
     * @param messageDTO message具体信息
     */
    public void sendMessage(MessageDTO messageDTO) {
        Message message = new Message();
        BeanUtils.copyProperties(messageDTO, message);
        message.setStatus(MessageStatusEnum.NORMAL.getCode());

        Integer affectedRows = messageMapper.insertMessage(message);
        if(affectedRows != 1){
            throw new MessageException("发布失败");
        }
        publishUpsert(message.getId(), message.getMessage());
    }

    /**
     * 删除留言
     * @param messageId 要删除的留言id
     */
    public void deleteMessage(Long messageId) {
        Message message = new Message();
        message.setId(messageId);
        message.setStatus(MessageStatusEnum.DELETE.getCode());
        Integer affectedRows = messageMapper.updateMessage(message);
        if(affectedRows != 1){
            throw new MessageException("删除失败");
        }
        searchEventPublisher.delete(EVENT_INDEX, messageId);
    }

    /** 发搜索事件（内容为空时不发） */
    private void publishUpsert(Long messageId, String content) {
        if (messageId == null || content == null || content.isBlank()) {
            return;
        }
        searchEventPublisher.upsert(EVENT_INDEX, messageId, java.util.Map.of("content", content));
    }

    /**
     * 顶栏公告：从 Redis 读 JSON 数组
     * @return null 表示从未设置过（前端用 config 默认值）；空数组表示用户明确清空
     */
    @Override
    public List<String> getNotice() {
        String json = stringRedisTemplate.opsForValue().get(RedisKeys.NOTICE_LIST);
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() { });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            log.warn("公告 JSON 解析失败，按未设置处理：{}", json, e);
            return null;
        }
    }

    /**
     * 顶栏公告：整体覆盖写入 Redis（最多 3 条，每条 ≤200 字）
     */
    @Override
    public void saveNotice(List<String> items) {
        List<String> list = new ArrayList<>();
        if (items != null) {
            for (String item : items) {
                String content = item == null ? "" : item.trim();
                if (content.isEmpty()) {
                    continue;
                }
                if (content.length() > NOTICE_MAX_LEN) {
                    throw new MessageException("每条公告不能超过 " + NOTICE_MAX_LEN + " 字");
                }
                list.add(content);
                if (list.size() >= NOTICE_MAX) {
                    break;
                }
            }
        }

        try {
            stringRedisTemplate.opsForValue().set(RedisKeys.NOTICE_LIST, objectMapper.writeValueAsString(list));
        } catch (Exception e) {
            log.error("公告写入 Redis 失败", e);
            throw new MessageException("公告保存失败");
        }
    }
}
