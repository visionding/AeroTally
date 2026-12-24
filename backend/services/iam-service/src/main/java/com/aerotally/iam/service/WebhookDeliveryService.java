package com.aerotally.iam.service;

import com.aerotally.common.core.id.PublicId;
import com.aerotally.iam.domain.entity.WebhookEntity;
import com.aerotally.iam.domain.mapper.WebhookMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Delivers domain events to matching active tenant webhooks with HMAC signatures, bounded concurrency
 * and a total per-event deadline. Failures are logged and never block the event handler.
 */
@Service
public class WebhookDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(WebhookDeliveryService.class);
    private static final int DELIVERY_POOL_SIZE = 4;
    private static final long EVENT_DEADLINE_MS = 8_000;
    private static final int EVENT_QUEUE_CAPACITY = 100;
    private static final int DELIVERY_QUEUE_CAPACITY = 100;
    private static final int MAX_WEBHOOKS_PER_EVENT = 50;

    private final WebhookMapper webhookMapper;
    private final WebhookTransport transport;
    private final ObjectMapper objectMapper;
    private final ThreadPoolExecutor eventExecutor;
    private final ThreadPoolExecutor deliveryExecutor;

    public WebhookDeliveryService(WebhookMapper webhookMapper,
                                  WebhookTransport transport,
                                  ObjectMapper objectMapper) {
        this.webhookMapper = webhookMapper;
        this.transport = transport;
        this.objectMapper = objectMapper;
        this.eventExecutor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(EVENT_QUEUE_CAPACITY),
                daemonFactory("webhook-event"),
                new ThreadPoolExecutor.AbortPolicy());
        this.deliveryExecutor = new ThreadPoolExecutor(
                DELIVERY_POOL_SIZE, DELIVERY_POOL_SIZE, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(DELIVERY_QUEUE_CAPACITY),
                daemonFactory("webhook-delivery"),
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        eventExecutor.shutdownNow();
        deliveryExecutor.shutdownNow();
    }

    /**
     * Consumes a plan-calculated event envelope and sends it to all subscribed webhooks for the tenant.
     * Synchronous variant used by tests; returns the number of successful deliveries.
     */
    public int handleEvent(String payloadJson) {
        EventEnvelope envelope = parseEnvelope(payloadJson);
        if (envelope == null) {
            return 0;
        }
        return deliver(envelope.tenantId(), envelope.event(), envelope.eventId(), payloadJson);
    }

    /**
     * Offloads event handling to a bounded single-thread executor so MQ listener threads do not block
     * on outbound HTTP while still servicing events in order.
     */
    public void handleEventAsync(String payloadJson) {
        try {
            eventExecutor.execute(() -> handleEvent(payloadJson));
        } catch (RejectedExecutionException ex) {
            log.warn("Dropping webhook event because the delivery queue is full");
        }
    }

    public int deliver(long tenantId, String event, String eventId, String payloadJson) {
        List<WebhookEntity> webhooks = webhookMapper.selectList(new LambdaQueryWrapper<WebhookEntity>()
                .eq(WebhookEntity::getTenantId, tenantId)
                .eq(WebhookEntity::getStatus, "ACTIVE"));
        List<WebhookEntity> targets = new ArrayList<>();
        for (WebhookEntity webhook : webhooks) {
            if (!subscribes(webhook, event)) {
                continue;
            }
            if (!WebhookUrlValidator.isAllowedForDelivery(webhook.getUrl())) {
                log.warn("Skipping webhook {} because destination is not allowed", webhook.getId());
                continue;
            }
            targets.add(webhook);
            if (targets.size() >= MAX_WEBHOOKS_PER_EVENT) {
                log.warn("Capping webhook delivery for tenant {} at {} targets", tenantId, MAX_WEBHOOKS_PER_EVENT);
                break;
            }
        }
        if (targets.isEmpty()) {
            return 0;
        }
        List<Future<Boolean>> futures = new ArrayList<>(targets.size());
        for (WebhookEntity webhook : targets) {
            try {
                futures.add(deliveryExecutor.submit(() -> deliverOne(webhook, event, eventId, payloadJson)));
            } catch (RejectedExecutionException ex) {
                log.warn("Skipping webhook {} because the delivery pool is saturated", webhook.getId());
            }
        }
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(EVENT_DEADLINE_MS);
        int delivered = 0;
        for (Future<Boolean> future : futures) {
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0) {
                future.cancel(true);
                continue;
            }
            try {
                if (Boolean.TRUE.equals(future.get(remainingNanos, TimeUnit.NANOSECONDS))) {
                    delivered += 1;
                }
            } catch (TimeoutException ex) {
                future.cancel(true);
                log.warn("Webhook delivery exceeded per-event deadline");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                future.cancel(true);
                break;
            } catch (ExecutionException ex) {
                log.warn("Webhook delivery failed: {}", ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage());
            }
        }
        return delivered;
    }

    /**
     * Immediately sends a webhook.test event to a single webhook and returns the delivery outcome.
     */
    public TestDeliveryResult deliverTest(WebhookEntity webhook) {
        String eventId = UUID.randomUUID().toString();
        String event = "webhook.test";
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "AeroTally webhook test");
        data.put("webhookId", PublicId.encode("wh", webhook.getId()));
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("event", event);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("tenantId", PublicId.encode("tn", webhook.getTenantId()));
        envelope.put("data", data);
        String payload;
        try {
            payload = objectMapper.writeValueAsString(envelope);
        } catch (Exception ex) {
            return new TestDeliveryResult(false, null, "测试事件序列化失败", eventId, event);
        }
        if (!WebhookUrlValidator.isAllowedForDelivery(webhook.getUrl())) {
            return new TestDeliveryResult(false, null, "目标地址不允许投递", eventId, event);
        }
        try {
            int status = transmit(webhook, event, eventId, payload);
            boolean delivered = status >= 200 && status < 300;
            String message = delivered ? "测试事件已送达" : "目标地址返回 HTTP " + status;
            return new TestDeliveryResult(delivered, status, message, eventId, event);
        } catch (RuntimeException ex) {
            return new TestDeliveryResult(false, null, "投递失败：" + ex.getMessage(), eventId, event);
        }
    }

    private boolean deliverOne(WebhookEntity webhook, String event, String eventId, String payloadJson) {
        try {
            int status = transmit(webhook, event, eventId, payloadJson);
            if (status >= 200 && status < 300) {
                return true;
            }
            log.warn("Webhook {} returned HTTP {}", webhook.getId(), status);
            return false;
        } catch (RuntimeException ex) {
            log.warn("Webhook {} delivery failed: {}", webhook.getId(), ex.getMessage());
            return false;
        }
    }

    private int transmit(WebhookEntity webhook, String event, String eventId, String payloadJson) {
        long timestamp = Instant.now().getEpochSecond();
        Map<String, String> headers = WebhookSigner.headers(webhook, event, eventId, payloadJson, timestamp);
        return transport.post(webhook.getUrl(), payloadJson, headers);
    }

    private EventEnvelope parseEnvelope(String payloadJson) {
        JsonNode node;
        try {
            node = objectMapper.readTree(payloadJson);
        } catch (Exception ex) {
            log.warn("Ignoring malformed webhook event payload: {}", ex.getMessage());
            return null;
        }
        String tenantPublicId = node.path("tenantId").asText("");
        String event = node.path("event").asText("");
        if (tenantPublicId.isBlank() || event.isBlank()) {
            log.warn("Ignoring webhook event without tenantId or event");
            return null;
        }
        long tenantId;
        try {
            tenantId = PublicId.decode("tn", tenantPublicId);
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring webhook event with invalid tenantId {}", tenantPublicId);
            return null;
        }
        return new EventEnvelope(tenantId, event, node.path("eventId").asText(UUID.randomUUID().toString()));
    }

    private boolean subscribes(WebhookEntity webhook, String event) {
        try {
            List<String> events = objectMapper.readValue(webhook.getEvents(), new TypeReference<List<String>>() { });
            return events.contains(event);
        } catch (Exception ex) {
            return false;
        }
    }

    private static ThreadFactory daemonFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    private record EventEnvelope(long tenantId, String event, String eventId) {
    }

    public record TestDeliveryResult(boolean delivered,
                                     Integer httpStatus,
                                     String message,
                                     String deliveryId,
                                     String event) {
    }
}
