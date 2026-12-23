package com.aerotally.flightplan.messaging;

import com.aerotally.common.core.messaging.MessagePublisher;
import com.aerotally.common.core.messaging.PublishedMessage;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

/**
 * RocketMQ-backed publisher; carries eventId and message headers on the Spring message.
 */
public class RocketMQMessagePublisher implements MessagePublisher {

    private final RocketMQTemplate rocketMQTemplate;

    public RocketMQMessagePublisher(RocketMQTemplate rocketMQTemplate) {
        this.rocketMQTemplate = rocketMQTemplate;
    }

    @Override
    public void publish(PublishedMessage message) {
        MessageBuilder<Object> builder = MessageBuilder.withPayload(message.payload())
                .setHeader("eventId", message.eventId())
                .setHeader("occurredAt", message.publishedAt().toString());
        message.headers().forEach(builder::setHeader);
        Message<Object> springMessage = builder.build();
        rocketMQTemplate.syncSend(message.topic(), springMessage);
    }
}
