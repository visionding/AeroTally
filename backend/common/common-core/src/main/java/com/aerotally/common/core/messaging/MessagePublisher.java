package com.aerotally.common.core.messaging;

/**
 * Minimal event publishing port; backed by RocketMQ in deployed profiles and by an in-memory bus locally.
 */
public interface MessagePublisher {

    void publish(PublishedMessage message);
}
