package com.aerotally.flightplan.outbox;

import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.core.trace.TraceContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes audit events into the transactional outbox. Must be called inside the business transaction
 * so that the event and the state change commit (or roll back) together.
 */
@Service
public class OutboxService {

    public static final String TOPIC_AUDIT = "at-audit-event";
    private static final String RESULT_SUCCESS = "SUCCESS";

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final boolean postgres;

    public OutboxService(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper, DataSource dataSource) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.postgres = detectPostgres(dataSource);
    }

    public String enqueueAudit(long tenantId, long actorId, String action, String resourceType,
                               String resourceId, Map<String, Object> detail) {
        String eventId = "evt_" + UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", action);
        data.put("resourceType", resourceType);
        data.put("resourceId", resourceId);
        data.put("result", RESULT_SUCCESS);
        if (detail != null && !detail.isEmpty()) {
            data.put("detail", detail);
        }
        String traceId = TraceContext.currentTraceId();
        if (traceId != null) {
            data.put("traceId", traceId);
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("event", TOPIC_AUDIT);
        envelope.put("occurredAt", now.toString());
        envelope.put("tenantId", PublicId.encode("tn", tenantId));
        envelope.put("actorId", PublicId.encode("usr", actorId));
        envelope.put("data", data);
        String payload;
        try {
            payload = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize outbox payload", ex);
        }
        String payloadParam = postgres ? "CAST(:payload AS jsonb)" : ":payload";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("eventId", eventId)
                .addValue("tenantId", tenantId)
                .addValue("aggregateType", truncate(resourceType, 64))
                .addValue("aggregateId", truncate(resourceId, 64))
                .addValue("eventType", truncate(action, 128))
                .addValue("topic", TOPIC_AUDIT)
                .addValue("payload", payload)
                .addValue("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        jdbc.update("INSERT INTO outbox_event (event_id, tenant_id, aggregate_type, aggregate_id, event_type, "
                + "topic, payload, status, retry_count, next_attempt_at, created_at) VALUES (:eventId, :tenantId, "
                + ":aggregateType, :aggregateId, :eventType, :topic, " + payloadParam
                + ", 'PENDING', 0, :now, :now)", params);
        return eventId;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static boolean detectPostgres(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            return connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres");
        } catch (SQLException ex) {
            return false;
        }
    }
}
