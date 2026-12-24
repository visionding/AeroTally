package com.aerotally.iam.service;

import com.aerotally.iam.domain.entity.WebhookEntity;
import com.aerotally.iam.domain.mapper.WebhookMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Delivers domain events to matching active tenant webhooks. Failures are logged and never block the caller.
 */
@Service
public class WebhookDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(WebhookDeliveryService.class);

    private final WebhookMapper webhookMapper;
    private final WebhookTransport transport;
    private final ObjectMapper objectMapper;

    public WebhookDeliveryService(WebhookMapper webhookMapper,
                                  WebhookTransport transport,
                                  ObjectMapper objectMapper) {
        this.webhookMapper = webhookMapper;
        this.transport = transport;
        this.objectMapper = objectMapper;
    }

    /**
     * Consumes a plan-calculated event envelope and sends it to all subscribed webhooks for the tenant.
     * Returns the number of successful deliveries for observability/tests.
     */
    public int handleEvent(String payloadJson) {
        JsonNode node;
        try {
            node = objectMapper.readTree(payloadJson);
        } catch (Exception ex) {
            log.warn("Ignoring malformed webhook event payload: {}", ex.getMessage());
            return 0;
        }
        String tenantPublicId = node.path("tenantId").asText("");
        String event = node.path("event").asText("");
        if (tenantPublicId.isBlank() || event.isBlank()) {
            log.warn("Ignoring webhook event without tenantId or event");
            return 0;
        }
        long tenantId;
        try {
            tenantId = com.aerotally.common.core.id.PublicId.decode("tn", tenantPublicId);
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring webhook event with invalid tenantId {}", tenantPublicId);
            return 0;
        }
        return deliver(tenantId, event, node.path("eventId").asText(UUID.randomUUID().toString()), payloadJson);
    }

    public int deliver(long tenantId, String event, String eventId, String payloadJson) {
        List<WebhookEntity> webhooks = webhookMapper.selectList(new LambdaQueryWrapper<WebhookEntity>()
                .eq(WebhookEntity::getTenantId, tenantId)
                .eq(WebhookEntity::getStatus, "ACTIVE"));
        int delivered = 0;
        for (WebhookEntity webhook : webhooks) {
            if (!subscribes(webhook, event)) {
                continue;
            }
            if (!WebhookUrlValidator.isAllowedForDelivery(webhook.getUrl())) {
                log.warn("Skipping webhook {} because destination is not allowed", webhook.getId());
                continue;
            }
            try {
                int status = transport.post(webhook.getUrl(), payloadJson, Map.of(
                        "X-AeroTally-Event", event,
                        "X-AeroTally-Delivery", eventId
                ));
                if (status >= 200 && status < 300) {
                    delivered += 1;
                } else {
                    log.warn("Webhook {} returned HTTP {}", webhook.getId(), status);
                }
            } catch (RuntimeException ex) {
                log.warn("Webhook {} delivery failed: {}", webhook.getId(), ex.getMessage());
            }
        }
        return delivered;
    }

    private boolean subscribes(WebhookEntity webhook, String event) {
        try {
            List<String> events = objectMapper.readValue(webhook.getEvents(), new TypeReference<List<String>>() { });
            return events.contains(event);
        } catch (Exception ex) {
            return false;
        }
    }
}
