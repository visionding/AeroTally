package com.aerotally.iam.messaging;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Consumes audit events produced through service outboxes in deployed profiles and persists them
 * into {@code audit_log} with eventId deduplication.
 */
@Component
@Profile("!memory")
@RocketMQMessageListener(topic = AuditEventHandler.TOPIC,
        consumerGroup = "${aerotally.audit.consumer-group:at-iam-audit}")
public class AuditEventConsumer implements RocketMQListener<String> {

    private final AuditEventHandler auditEventHandler;

    public AuditEventConsumer(AuditEventHandler auditEventHandler) {
        this.auditEventHandler = auditEventHandler;
    }

    @Override
    public void onMessage(String message) {
        auditEventHandler.handle(message);
    }
}
