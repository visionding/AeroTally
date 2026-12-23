package com.aerotally.flightplan.messaging;

import com.aerotally.common.core.messaging.InMemoryMessagePublisher;
import com.aerotally.common.core.messaging.PublishedMessage;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.Message;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class MessagingTest {

    @Test
    void inMemoryPublisherNotifiesSubscribersAndKeepsHistory() {
        InMemoryMessagePublisher publisher = new InMemoryMessagePublisher();
        List<Object> received = new ArrayList<>();
        Runnable unsubscribe = publisher.subscribe("at-audit-event", message -> received.add(message.payload()));

        PublishedMessage first = PublishedMessage.of("at-audit-event", "evt-1", "payload-1");
        publisher.publish(first);
        publisher.publish(PublishedMessage.of("at-other", "evt-2", "payload-2"));
        unsubscribe.run();
        publisher.publish(PublishedMessage.of("at-audit-event", "evt-3", "payload-3"));

        assertThat(received).containsExactly("payload-1");
        assertThat(publisher.published("at-audit-event")).extracting(PublishedMessage::eventId)
                .containsExactly("evt-1", "evt-3");
        assertThat(publisher.published("at-other")).hasSize(1);
    }

    @Test
    void inMemoryPublisherIsolatesSubscriberFailures() {
        InMemoryMessagePublisher publisher = new InMemoryMessagePublisher();
        List<String> healthy = new ArrayList<>();
        publisher.subscribe("at-audit-event", message -> {
            throw new IllegalStateException("boom");
        });
        publisher.subscribe("at-audit-event", message -> healthy.add(message.eventId()));

        publisher.publish(PublishedMessage.of("at-audit-event", "evt-1", "payload"));

        assertThat(healthy).containsExactly("evt-1");
    }

    @Test
    void rocketMqPublisherSendsEnvelopeHeadersAndPayload() {
        RocketMQTemplate template = mock(RocketMQTemplate.class);
        RocketMQMessagePublisher publisher = new RocketMQMessagePublisher(template);
        Instant occurredAt = Instant.parse("2026-01-01T00:00:00Z");
        PublishedMessage message = new PublishedMessage(
                "at-audit-event", "evt-1", Map.of("planId", "fp_1"), Map.of("traceparent", "00-abc"), occurredAt);

        publisher.publish(message);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Message<Object>> captor = ArgumentCaptor.forClass(Message.class);
        verify(template).syncSend(eq("at-audit-event"), captor.capture());
        Message<Object> sent = captor.getValue();
        assertThat(sent.getPayload()).isEqualTo(Map.of("planId", "fp_1"));
        assertThat(sent.getHeaders().get("eventId")).isEqualTo("evt-1");
        assertThat(sent.getHeaders().get("occurredAt")).isEqualTo("2026-01-01T00:00:00Z");
        assertThat(sent.getHeaders().get("traceparent")).isEqualTo("00-abc");
    }
}
