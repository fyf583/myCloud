package com.fyf.index;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.stereotype.Component;

/**
 * 把 Elasticsearch 纳入 /actuator/health。
 * <p>
 * 为什么需要：搜索索引是旁路，但 ES 挂掉后搜索会一直失败、消息会进 DLQ；
 * 没有这个探针时 {@code /actuator/health} 仍然显示 UP，监控发现不了。
 * <p>
 * 用「索引是否存在」做一次轻量往返来探测连通性；索引缺失也算 DOWN（写入会失败）。
 * 单独访问：{@code GET /actuator/health/elasticsearch}
 */
@Component
@ConditionalOnProperty(prefix = "mycloud.search", name = "es-enabled", havingValue = "true")
public class ElasticsearchHealthIndicator implements HealthIndicator {

    private final ElasticsearchOperations operations;

    public ElasticsearchHealthIndicator(ElasticsearchOperations operations) {
        this.operations = operations;
    }

    @Override
    public Health health() {
        try {
            boolean exists = operations.indexOps(SearchDocument.class).exists();
            if (!exists) {
                return Health.down().withDetail("reason", "索引不存在").build();
            }
            return Health.up().withDetail("index", "mycloud_search").build();
        } catch (Exception e) {
            return Health.down(e).build();
        }
    }
}