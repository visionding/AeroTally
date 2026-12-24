package com.aerotally.flightplan.outbox;

import com.aerotally.common.core.messaging.MessagePublisher;
import com.aerotally.common.core.messaging.PublishedMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Relays pending outbox rows to RocketMQ (or the in-memory bus locally). Delivery is at-least-once;
 * consumers deduplicate on eventId.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final MessagePublisher messagePublisher;
    private final int batchSize;
    private final int maxAttempts;
    private final long baseBackoffSeconds;
    private final long staleLockSeconds;
    private final boolean schedulingEnabled;

    public OutboxRelay(NamedParameterJdbcTemplate jdbc,
                       MessagePublisher messagePublisher,
                       @Value("${aerotally.outbox.batch-size:50}") int batchSize,
                       @Value("${aerotally.outbox.max-attempts:5}") int maxAttempts,
                       @Value("${aerotally.outbox.base-backoff-seconds:5}") long baseBackoffSeconds,
                       @Value("${aerotally.outbox.stale-lock-seconds:300}") long staleLockSeconds,
                       @Value("${aerotally.outbox.scheduling-enabled:true}") boolean schedulingEnabled) {
        this.jdbc = jdbc;
        this.messagePublisher = messagePublisher;
        this.batchSize = Math.max(1, batchSize);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.baseBackoffSeconds = Math.max(1, baseBackoffSeconds);
        this.staleLockSeconds = Math.max(1, staleLockSeconds);
        this.schedulingEnabled = schedulingEnabled;
    }

    @Scheduled(fixedDelayString = "${aerotally.outbox.poll-interval-ms:2000}",
            initialDelayString = "${aerotally.outbox.initial-delay-ms:2000}")
    public void flush() {
        if (!schedulingEnabled) {
            return;
        }
        try {
            recoverStaleLocks();
        } catch (RuntimeException ex) {
            log.warn("Outbox stale-lock recovery failed: {}", ex.getClass().getSimpleName());
        }
        relayPending();
    }

    public int relayPending() {
        List<OutboxRow> rows = jdbc.query("""
                SELECT id, event_id, tenant_id, event_type, topic,
                       CAST(payload AS VARCHAR) AS payload, retry_count, created_at
                FROM outbox_event
                WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY id
                LIMIT :limit
                """, new MapSqlParameterSource().addValue("limit", batchSize), (rs, rowNum) -> new OutboxRow(
                rs.getLong("id"),
                rs.getString("event_id"),
                (Long) rs.getObject("tenant_id"),
                rs.getString("event_type"),
                rs.getString("topic"),
                rs.getString("payload"),
                rs.getInt("retry_count"),
                rs.getTimestamp("created_at").toInstant()));
        int sent = 0;
        for (OutboxRow row : rows) {
            if (!claim(row.id())) {
                continue;
            }
            try {
                Map<String, String> headers = new LinkedHashMap<>();
                headers.put("eventType", row.eventType());
                if (row.tenantId() != null) {
                    headers.put("tenantId", String.valueOf(row.tenantId()));
                }
                messagePublisher.publish(new PublishedMessage(row.topic(), row.eventId(), row.payload(),
                        headers, row.createdAt()));
                markSent(row.id());
                sent++;
            } catch (RuntimeException ex) {
                markFailed(row.id(), row.retryCount() + 1);
                log.warn("Outbox publish failed eventId={} topic={} attempt={}: {}",
                        row.eventId(), row.topic(), row.retryCount() + 1, ex.getClass().getSimpleName());
            }
        }
        return sent;
    }

    int recoverStaleLocks() {
        Instant cutoff = Instant.now().minus(staleLockSeconds, ChronoUnit.SECONDS);
        return jdbc.update("UPDATE outbox_event SET status = 'PENDING', locked_at = NULL "
                + "WHERE status = 'SENDING' AND locked_at < :cutoff",
                new MapSqlParameterSource().addValue("cutoff", toDbTime(cutoff)));
    }

    private boolean claim(long id) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("now", toDbTime(Instant.now()));
        int updated = jdbc.update("UPDATE outbox_event SET status = 'SENDING', locked_at = :now "
                + "WHERE id = :id AND status = 'PENDING'", params);
        return updated == 1;
    }

    private void markSent(long id) {
        jdbc.update("UPDATE outbox_event SET status = 'SENT', sent_at = :now, locked_at = NULL WHERE id = :id",
                new MapSqlParameterSource().addValue("id", id).addValue("now", toDbTime(Instant.now())));
    }

    private void markFailed(long id, int attempts) {
        Instant now = Instant.now();
        boolean exhausted = attempts >= maxAttempts;
        Instant nextAttempt = now.plusSeconds(backoffSeconds(attempts));
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("status", exhausted ? "FAILED" : "PENDING")
                .addValue("retryCount", attempts)
                .addValue("nextAttemptAt", toDbTime(nextAttempt));
        jdbc.update("UPDATE outbox_event SET status = :status, retry_count = :retryCount, "
                + "next_attempt_at = :nextAttemptAt, locked_at = NULL WHERE id = :id", params);
    }

    private static OffsetDateTime toDbTime(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    long backoffSeconds(int attempts) {
        long multiplier = 1L << Math.min(Math.max(attempts - 1, 0), 10);
        return Math.min(300L, baseBackoffSeconds * multiplier);
    }

    private record OutboxRow(long id, String eventId, Long tenantId, String eventType, String topic,
                             String payload, int retryCount, Instant createdAt) {
    }
}
