package com.fyf.event;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 搜索事件的 MQ 拓扑（交换机 / 队列 / 死信）。
 * <p>
 * 只有 {@code mycloud.mq.enabled=true} 时才声明，因此默认的本地模式不会向 broker 注册任何东西。
 * 生产者和消费者共用这份声明，保证两边参数一致（队列参数不一致会触发 PRECONDITION_FAILED）。
 */
@Configuration
@ConditionalOnProperty(prefix = "mycloud.mq", name = "enabled", havingValue = "true")
public class MqTopology {

    /** 主交换机（topic） */
    public static final String EXCHANGE = "mycloud.search";

    /** 主队列 */
    public static final String QUEUE = "mycloud.search.queue";

    /** 死信交换机 / 队列 */
    public static final String DLX = "mycloud.search.dlx";
    public static final String DLQ = "mycloud.search.queue.dlq";

    /** 死信路由键 */
    public static final String DEAD_ROUTING_KEY = "dead";

    @Bean
    public TopicExchange searchExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean
    public Queue searchQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(DEAD_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding searchBinding(@Qualifier("searchQueue") Queue queue,
                                 @Qualifier("searchExchange") TopicExchange exchange) {
        // 业务侧路由键是「索引名.操作」如 note.upsert，这里全部收下
        return BindingBuilder.bind(queue).to(exchange).with("#");
    }

    @Bean
    public TopicExchange searchDeadLetterExchange() {
        return ExchangeBuilder.topicExchange(DLX).durable(true).build();
    }

    @Bean
    public Queue searchDeadLetterQueue() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding searchDeadLetterBinding(@Qualifier("searchDeadLetterQueue") Queue queue,
                                           @Qualifier("searchDeadLetterExchange") TopicExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with(DEAD_ROUTING_KEY);
    }
}
