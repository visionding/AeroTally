package com.aerotally.iam.messaging;

import com.aerotally.common.core.id.PublicId;
import com.aerotally.iam.service.AuditLogService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * Parses {@code at-audit-event} envelopes from other services and writes them idempotently into
 * {@code audit_log}. Malformed messages are logged and acknowledged; transient DB errors propagate so
 * RocketMQ retries the delivery.
 */
@Service
public class AuditEventHandler {

    public static final String TOPIC = "at-audit-event";
    private static final Logger log = LoggerFactory.getLogger(AuditEventHandler.class);

    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public AuditEventHandler(AuditLogService auditLogService, ObjectMapper objectMapper) {
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
    }

    /**
     * @return true when a new audit row was written; false for duplicate or ignored messages
     */
    public boolean handle(String message) {
        if (message == null || message.isBlank()) {
            log.warn("Ignoring empty at-audit-event message");
            return false;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(message);
        } catch (Exception ex) {
            log.warn("Ignoring malformed at-audit-event message: {}", ex.getClass().getSimpleName());
            return false;
        }
        String eventId = text(root, "eventId");
        String event = text(root, "event");
        JsonNode data = root.path("data");
        String action = text(data, "action");
        if (eventId == null || (event != null && !TOPIC.equals(event)) || action == null) {
            log.warn("Ignoring invalid at-audit-event message eventId={}", eventId);
            return false;
        }
        Long tenantId;
        Long actorId;
        try {
            tenantId = decodeOptional("tn", text(root, "tenantId"));
            actorId = decodeOptional("usr", text(root, "actorId"));
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring at-audit-event with invalid identifiers eventId={}", eventId);
            return false;
        }
        String result = text(data, "result");
        Map<String, Object> detail = Map.of();
        JsonNode detailNode = data.get("detail");
        if (detailNode != null && detailNode.isObject()) {
            detail = objectMapper.convertValue(detailNode, new TypeReference<Map<String, Object>>() {
            });
        }
        String resourceType = text(data, "resourceType");
        if (resourceType == null) {
            resourceType = "UNKNOWN";
        }
        String resourceId = text(data, "resourceId");
        String traceId = text(data, "traceId");
        OffsetDateTime occurredAt = parseOccurredAt(text(root, "occurredAt"));
        return auditLogService.recordEvent(eventId, tenantId, actorId, action, resourceType, resourceId,
                result, detail, traceId, occurredAt);
    }

    private static String text(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text;
    }

    private static Long decodeOptional(String prefix, String value) {
        if (value == null) {
            return null;
        }
        return PublicId.decode(prefix, value);
    }

    private static OffsetDateTime parseOccurredAt(String value) {
        if (value == null) {
            return OffsetDateTime.now(ZoneOffset.UTC);
        }
        try {
            return Instant.parse(value).atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException ex) {
            return OffsetDateTime.now(ZoneOffset.UTC);
        }
    }
}
