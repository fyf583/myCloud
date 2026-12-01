package com.fyf.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 发布器单测：验证「默认关闭不发消息」「开启后路由键正确」「发送失败不影响调用方」三条约定。
 */
class SearchEventPublisherTest {

    private SearchEventPublisher newPublisher(RabbitTemplate rabbitTemplate, boolean enabled) {
        SearchEventPublisher publisher = new SearchEventPublisher(rabbitTemplate, new ObjectMapper());
        ReflectionTestUtils.setField(publisher, "enabled", enabled);
        ReflectionTestUtils.setField(publisher, "exchange", "mycloud.search");
        return publisher;
    }

    @Test
    void disabledPublisherDoesNotTouchBroker() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        SearchEventPublisher publisher = newPublisher(rabbitTemplate, false);

        publisher.upsert("note", 1L, Map.of("content", "hello"));
        publisher.delete("note", 1L);

        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    void enabledPublisherUsesIndexAndOpAsRoutingKey() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        SearchEventPublisher publisher = newPublisher(rabbitTemplate, true);

        publisher.upsert("note", 7L, Map.of("content", "hello"));
        publisher.delete("note", 7L);

        verify(rabbitTemplate).convertAndSend(eq("mycloud.search"), eq("note.upsert"), any(Object.class));
        verify(rabbitTemplate).convertAndSend(eq("mycloud.search"), eq("note.delete"), any(Object.class));
    }

    @Test
    void brokerFailureIsSwallowed() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doThrow(new RuntimeException("broker down"))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));
        SearchEventPublisher publisher = newPublisher(rabbitTemplate, true);

        assertThatCode(() -> publisher.upsert("note", 1L, Map.of())).doesNotThrowAnyException();
    }
}
