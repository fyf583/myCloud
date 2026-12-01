package com.fyf.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 搜索事件发布器。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>{@code mycloud.mq.enabled=false}（默认）时静默跳过，业务代码无需关心 MQ 是否部署</li>
 *   <li>有事务时注册 afterCommit：数据真正提交后才发事件，避免"发了事件但事务回滚"</li>
 *   <li>发送失败只记 WARN，<b>绝不向业务抛异常</b>：搜索是旁路能力，不能拖垮主流程</li>
 * </ul>
 */
@Component
public class SearchEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SearchEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    @Value("${mycloud.mq.enabled:false}")
    private boolean enabled;

    @Value("${mycloud.mq.exchange:mycloud.search}")
    private String exchange;

    public SearchEventPublisher(RabbitTemplate rabbitTemplate, ObjectMapper objectMapper) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 发布一条搜索事件；失败不影响调用方。
     */
    public void publish(SearchEvent event) {
        if (!enabled || event == null) {
            return;
        }
        if (event.getOccurredAt() <= 0) {
            event.setOccurredAt(System.currentTimeMillis());
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(event);
                }
            });
        } else {
            send(event);
        }
    }

    /** 便捷方法：UPSERT */
    public void upsert(String index, Long id, java.util.Map<String, Object> payload) {
        publish(SearchEvent.builder().index(index).op(SearchOp.UPSERT).id(id).payload(payload).build());
    }

    /** 便捷方法：DELETE */
    public void delete(String index, Long id) {
        publish(SearchEvent.builder().index(index).op(SearchOp.DELETE).id(id).build());
    }

    private void send(SearchEvent event) {
        String routingKey = event.getIndex() + "." + event.getOp().name().toLowerCase();
        try {
            String body = objectMapper.writeValueAsString(event);
            rabbitTemplate.convertAndSend(exchange, routingKey, body);
            log.debug("搜索事件已发送 exchange={} routingKey={} id={}", exchange, routingKey, event.getId());
        } catch (Exception e) {
            log.warn("搜索事件发送失败（不影响业务）index={} op={} id={} : {}",
                    event.getIndex(), event.getOp(), event.getId(), e.getMessage());
        }
    }
}
