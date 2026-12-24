package com.aerotally.flightplan.outbox;

import com.aerotally.common.core.messaging.InMemoryMessagePublisher;
import com.aerotally.common.core.messaging.MessagePublisher;
import com.aerotally.common.core.messaging.PublishedMessage;
import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.client.QuotaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "aerotally.outbox.initial-delay-ms=3600000",
        "aerotally.outbox.poll-interval-ms=3600000",
        "aerotally.outbox.scheduling-enabled=false"
})
@ActiveProfiles("memory")
class OutboxRelayTest {

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private JdbcTemplate plainJdbc;

    @Autowired
    private InMemoryMessagePublisher messagePublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockBean
    private NavdataClient navdataClient;

    @MockBean
    private AeroInfoClient aeroInfoClient;

    @MockBean
    private QuotaClient quotaClient;

    @BeforeEach
    void clean() {
        plainJdbc.update("DELETE FROM outbox_event");
        messagePublisher.clear();
    }

    private String enqueueAudit() {
        return new TransactionTemplate(transactionManager).execute(status ->
                outboxService.enqueueAudit(1L, 2L, "flightplan.calculated", "flight_plan", "fp_10",
                        Map.of("planNo", "AT-TEST-0001")));
    }

    private OutboxRelay relay(MessagePublisher publisher, int maxAttempts) {
        return new OutboxRelay(jdbc, publisher, 50, maxAttempts, 1, 300, true);
    }

    @Test
    void pendingAuditEventIsPublishedAndMarkedSent() {
        String eventId = enqueueAudit();
        Integer pending = plainJdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE status = 'PENDING'", Integer.class);
        assertThat(pending).isEqualTo(1);

        OutboxRelay outboxRelay = relay(messagePublisher, 5);
        assertThat(outboxRelay.relayPending()).isEqualTo(1);
        assertThat(outboxRelay.relayPending()).isZero();

        var events = messagePublisher.published("at-audit-event");
        assertThat(events).hasSize(1);
        PublishedMessage message = events.get(0);
        assertThat(message.eventId()).isEqualTo(eventId);
        assertThat(String.valueOf(message.payload()))
                .contains("\"event\":\"at-audit-event\"")
                .contains("\"action\":\"flightplan.calculated\"")
                .contains("\"tenantId\":\"tn_1\"")
                .contains("\"actorId\":\"usr_2\"");
        assertThat(message.headers()).containsEntry("eventType", "flightplan.calculated")
                .containsEntry("tenantId", "1");
        String status = plainJdbc.queryForObject("SELECT status FROM outbox_event WHERE event_id = ?",
                String.class, eventId);
        assertThat(status).isEqualTo("SENT");
    }

    @Test
    void failedPublishRetriesWithBackoffThenMarksFailed() {
        String eventId = enqueueAudit();
        MessagePublisher failing = message -> {
            throw new IllegalStateException("broker down");
        };
        OutboxRelay outboxRelay = relay(failing, 2);

        assertThat(outboxRelay.relayPending()).isZero();
        Map<String, Object> first = plainJdbc.queryForMap(
                "SELECT status, retry_count FROM outbox_event WHERE event_id = ?", eventId);
        assertThat(first.get("status")).isEqualTo("PENDING");
        assertThat(((Number) first.get("retry_count")).intValue()).isEqualTo(1);

        // Force the retry due now, then exceed max attempts.
        plainJdbc.update("UPDATE outbox_event SET next_attempt_at = ? WHERE event_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(5)), eventId);
        assertThat(outboxRelay.relayPending()).isZero();
        Map<String, Object> second = plainJdbc.queryForMap(
                "SELECT status, retry_count FROM outbox_event WHERE event_id = ?", eventId);
        assertThat(second.get("status")).isEqualTo("FAILED");
        assertThat(((Number) second.get("retry_count")).intValue()).isEqualTo(2);
        assertThat(messagePublisher.published("at-audit-event")).isEmpty();
    }

    @Test
    void staleSendingLockIsRecoveredToPending() {
        String eventId = enqueueAudit();
        plainJdbc.update("UPDATE outbox_event SET status = 'SENDING', locked_at = ? WHERE event_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(600)), eventId);
        OutboxRelay outboxRelay = relay(messagePublisher, 5);

        assertThat(outboxRelay.recoverStaleLocks()).isEqualTo(1);
        assertThat(plainJdbc.queryForObject("SELECT status FROM outbox_event WHERE event_id = ?",
                String.class, eventId)).isEqualTo("PENDING");
    }
}
