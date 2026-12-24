package com.aerotally.iam.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Fans a plan-calculated event out to in-app notifications and tenant webhooks.
 */
@Service
public class PlanCalculatedEventHandler {

    private static final Logger log = LoggerFactory.getLogger(PlanCalculatedEventHandler.class);

    private final NotificationService notificationService;
    private final WebhookDeliveryService webhookDeliveryService;

    public PlanCalculatedEventHandler(NotificationService notificationService,
                                      WebhookDeliveryService webhookDeliveryService) {
        this.notificationService = notificationService;
        this.webhookDeliveryService = webhookDeliveryService;
    }

    public void handleEvent(String payloadJson) {
        try {
            notificationService.handleEvent(payloadJson);
        } catch (RuntimeException ex) {
            log.warn("Failed to create notifications for event: {}", ex.getMessage());
        }
        webhookDeliveryService.handleEventAsync(payloadJson);
    }
}
