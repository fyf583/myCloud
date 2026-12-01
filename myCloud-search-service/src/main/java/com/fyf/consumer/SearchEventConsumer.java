package com.fyf.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fyf.event.MqTopology;
import com.fyf.event.SearchEvent;
import com.fyf.index.SearchIndexer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 搜索事件消费者。
 * <p>
 * 只在 {@code mycloud.mq.enabled=true} 时注册监听：本地模式（默认）下不会尝试连接 broker，
 * 也就不会出现启动即重连刷日志的问题。
 * <p>
 * 处理失败抛 {@link AmqpRejectAndDontRequeueException}，配合 {@code default-requeue-rejected=false}
 * 让消息进入死信队列，避免无限重投。
 */
@Component
@ConditionalOnProperty(prefix = "mycloud.mq", name = "enabled", havingValue = "true")
public class SearchEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(SearchEventConsumer.class);

    private final SearchIndexer searchIndexer;
    private final ObjectMapper objectMapper;

    public SearchEventConsumer(SearchIndexer searchIndexer, ObjectMapper objectMapper) {
        this.searchIndexer = searchIndexer;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = MqTopology.QUEUE)
    public void onEvent(String body) {
        try {
            SearchEvent event = objectMapper.readValue(body, SearchEvent.class);
            searchIndexer.apply(event);
            log.info("收到搜索事件 index={} op={} id={}（累计 {} 条）",
                    event.getIndex(), event.getOp(), event.getId(),
                    searchIndexer.stats().get(event.getIndex()));
        } catch (Exception e) {
            log.error("搜索事件处理失败，转入死信队列：{}", body, e);
            throw new AmqpRejectAndDontRequeueException("search event failed", e);
        }
    }
}
