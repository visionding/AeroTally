package com.aerotally.common.core.messaging;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Transport-neutral event envelope shared by in-memory and RocketMQ publishers.
 */
public record PublishedMessage(
        String topic,
        String eventId,
        Object payload,
        Map<String, String> headers,
        Instant publishedAt) {

    public PublishedMessage {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("topic must not be blank");
        }
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        Objects.requireNonNull(payload, "payload must not be null");
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        publishedAt = publishedAt == null ? Instant.now() : publishedAt;
    }

    public static PublishedMessage of(String topic, String eventId, Object payload) {
        return new PublishedMessage(topic, eventId, payload, Map.of(), Instant.now());
    }
}
