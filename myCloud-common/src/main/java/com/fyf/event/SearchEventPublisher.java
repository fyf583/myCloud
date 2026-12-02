package com.fyf.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 搜索事件发布器。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>{@code mycloud.mq.enabled=false}（默认）时静默跳过，业务代码无需关心 MQ 是否部署</li>
 *   <li>有事务时注册 afterCommit：数据真正提交后才发事件，避免"发了事件但事务回滚"</li>
 *   <li>发送失败只记 WARN，<b>绝不向业务抛异常</b>：搜索是旁路能力，不能拖垮主流程</li>
 *   <li><b>默认异步发送</b>：broker 不可达时 {@code convertAndSend} 会阻塞到连接超时
 *       （3s），同步发送会把写接口一起拖慢。这里用「单线程 + 有界队列」把发送挪出请求线程，
 *       队列满时丢弃并告警（搜索事件可丢，业务数据不丢）。</li>
 * </ul>
 */
@Component
public class SearchEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SearchEventPublisher.class);

    /** 异步发送队列容量：积压超过这个数就丢弃（说明 broker 长时间不可用） */
    private static final int QUEUE_CAPACITY = 1000;

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    @Value("${mycloud.mq.enabled:false}")
    private boolean enabled;

    @Value("${mycloud.mq.exchange:mycloud.search}")
    private String exchange;

    /** 默认异步；单测里置 false 以保持同步断言 */
    @Value("${mycloud.mq.async:true}")
    private boolean async;

    /**
     * 单线程足够：发送是 IO 密集且要求顺序（同一文档的后写要覆盖前写），
     * 队列有界是为了在 broker 长时间挂掉时保护内存。
     */
    private final ExecutorService executor = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(QUEUE_CAPACITY),
            runnable -> {
                Thread thread = new Thread(runnable, "search-event-publisher");
                thread.setDaemon(true);
                return thread;
            },
            (runnable, pool) -> log.warn("搜索事件发送队列已满（{}），丢弃本条事件", QUEUE_CAPACITY));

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

    /** 异步（默认）或同步发送；异步任务里再兜一层异常，避免线程池被打断 */
    private void send(SearchEvent event) {
        if (!async) {
            doSend(event);
            return;
        }
        try {
            executor.execute(() -> doSend(event));
        } catch (RejectedExecutionException e) {
            // 线程池已关闭（应用停机中），忽略即可
            log.warn("搜索事件发送器已关闭，丢弃事件 id={}", event.getId());
        }
    }

    private void doSend(SearchEvent event) {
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

    /** 停机时给队列里的事件最多 3 秒把消息发完 */
    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
