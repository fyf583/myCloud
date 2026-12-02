package com.fyf.service;

import com.fyf.event.MqTopology;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 死信队列运维：查看积压 + 手动重放。
 * <p>
 * 为什么不做自动重放：消费失败的消息会被再次投回主队列 → 再次失败 → 又进 DLQ，
 * 形成无限循环。这里只提供手动入口，由人判断是「临时故障（ES 短暂不可用）」
 * 还是「毒消息（JSON 格式错误）」。
 */
@Service
@ConditionalOnProperty(prefix = "mycloud.mq", name = "enabled", havingValue = "true")
public class DlqService {

    private static final Logger log = LoggerFactory.getLogger(DlqService.class);

    /** 单次重放上限，避免一次把积压全部塞回主队列 */
    private static final int MAX_REPLAY = 100;

    private final RabbitTemplate rabbitTemplate;

    public DlqService(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    /** 死信队列当前积压条数（-1 表示查询失败，比如 broker 不可用） */
    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("queue", MqTopology.DLQ);
        try {
            Long count = rabbitTemplate.execute(channel -> channel.messageCount(MqTopology.DLQ));
            result.put("messages", count == null ? -1L : count);
        } catch (Exception e) {
            result.put("messages", -1L);
            result.put("error", e.getMessage());
        }
        return result;
    }

    /**
     * 把死信重新投回主交换机；路由键取 {@code x-death} 里记录的原始路由键。
     *
     * @param max 本次最多重放多少条（1..100）
     * @return 实际重放条数
     */
    public int replay(int max) {
        int limit = max <= 0 ? 10 : Math.min(max, MAX_REPLAY);
        int replayed = 0;
        for (int i = 0; i < limit; i++) {
            Message message = rabbitTemplate.receive(MqTopology.DLQ, 200);
            if (message == null) {
                break;
            }
            String routingKey = originalRoutingKey(message);
            if (routingKey == null) {
                log.warn("死信缺少 x-death 路由键，已丢弃 messageId={}",
                        message.getMessageProperties().getMessageId());
                continue;
            }
            rabbitTemplate.send(MqTopology.EXCHANGE, routingKey, message);
            replayed++;
        }
        log.info("死信重放完成：{} 条", replayed);
        return replayed;
    }

    /** 从 x-death[0].routing-keys[0] 取原始路由键（如 note.upsert） */
    private String originalRoutingKey(Message message) {
        Object death = message.getMessageProperties().getHeader("x-death");
        if (!(death instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        Object first = list.get(0);
        if (!(first instanceof Map<?, ?> map)) {
            return null;
        }
        Object keys = map.get("routing-keys");
        if (keys instanceof List<?> routingKeys && !routingKeys.isEmpty()) {
            return String.valueOf(routingKeys.get(0));
        }
        return null;
    }
}