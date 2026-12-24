package com.aerotally.iam.messaging;

import com.aerotally.iam.service.WebhookDeliveryService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Consumes plan-calculated events from RocketMQ in deployed profiles and fans them out to tenant webhooks.
 */
@Component
@Profile("!memory")
@RocketMQMessageListener(topic = "at-plan-calculated", consumerGroup = "${aerotally.webhook.consumer-group:at-iam-webhook}")
public class PlanCalculatedWebhookListener implements RocketMQListener<String> {

    private final WebhookDeliveryService deliveryService;

    public PlanCalculatedWebhookListener(WebhookDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @Override
    public void onMessage(String message) {
        deliveryService.handleEvent(message);
    }
}
