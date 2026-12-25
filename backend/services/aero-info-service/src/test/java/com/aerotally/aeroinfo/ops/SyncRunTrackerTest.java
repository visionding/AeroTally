package com.aerotally.aeroinfo.ops;

import com.aerotally.aeroinfo.generated.model.OpsSyncRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncRunTrackerTest {

    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:sync_run_tracker_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS sync_run");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration-h2/V1__sync_run.sql"))
                .execute(dataSource);
    }

    @Test
    void tracksSuccessAndFailureAndPersistsAcrossInstances() {
        SyncRunTracker writer = new SyncRunTracker(jdbc);
        Instant startedAt = Instant.now().minusSeconds(30).plusNanos(789);

        writer.recordSuccess("NOTAM", "MOCK", startedAt, 15, 3);
        String weather = writer.track("WEATHER", "MOCK", () -> "ok", value -> 2);
        assertThat(weather).isEqualTo("ok");
        assertThatThrownBy(() -> writer.track("NOTAM", "FAA_NOTAM", () -> {
            throw new IllegalStateException("upstream timeout");
        }, value -> 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("upstream timeout");

        SyncRunTracker reader = new SyncRunTracker(jdbc);
        List<OpsSyncRun> runs = reader.recent(10);

        assertThat(runs).hasSize(3);
        assertThat(runs.get(0).getId()).startsWith("sr_");
        assertThat(runs.get(0).getDataset()).isEqualTo(OpsSyncRun.DatasetEnum.NOTAM);
        assertThat(runs.get(0).getProvider()).isEqualTo("FAA_NOTAM");
        assertThat(runs.get(0).getStatus()).isEqualTo(OpsSyncRun.StatusEnum.FAILED);
        assertThat(runs.get(0).getFailed()).isEqualTo(1);
        assertThat(runs.get(0).getLastSuccessAt()).isNotNull();

        assertThat(runs.get(1).getDataset()).isEqualTo(OpsSyncRun.DatasetEnum.WEATHER);
        assertThat(runs.get(1).getStatus()).isEqualTo(OpsSyncRun.StatusEnum.SUCCESS);
        assertThat(runs.get(1).getFetched()).isEqualTo(2);
        assertThat(runs.get(1).getUpserted()).isZero();
        assertThat(runs.get(1).getLastSuccessAt()).isNotNull();

        assertThat(runs.get(2).getDataset()).isEqualTo(OpsSyncRun.DatasetEnum.NOTAM);
        assertThat(runs.get(2).getStatus()).isEqualTo(OpsSyncRun.StatusEnum.SUCCESS);
        assertThat(runs.get(2).getStartedAt().toInstant()).isEqualTo(startedAt.truncatedTo(ChronoUnit.MICROS));
        assertThat(runs.get(2).getDurationMs()).isEqualTo(15);
        assertThat(runs.get(2).getFetched()).isEqualTo(3);
        assertThat(runs.get(2).getLastSuccessAt()).isNotNull();

        String errorCode = jdbc.queryForObject(
                "SELECT error_code FROM sync_run WHERE status = 'FAILED'", String.class);
        assertThat(errorCode).isEqualTo("PROVIDER_ERROR");

        assertThat(reader.recent(1)).hasSize(1);
        assertThat(reader.recent(0)).isEmpty();
        assertThat(reader.recent(-1)).isEmpty();
    }

    @Test
    void persistsOnlyStableErrorCodesAndDefaultsBlankProvider() {
        SyncRunTracker tracker = new SyncRunTracker(jdbc);
        String longMessage = "secret-token=abc123 " + "x".repeat(700);
        assertThatThrownBy(() -> tracker.track("WEATHER", " ", () -> {
            throw new IllegalStateException(longMessage);
        }, value -> 0)).isInstanceOf(IllegalStateException.class);

        String stored = jdbc.queryForObject(
                "SELECT error_code FROM sync_run WHERE status = 'FAILED'", String.class);
        assertThat(stored).isEqualTo("PROVIDER_ERROR");

        OpsSyncRun run = tracker.recent(1).get(0);
        assertThat(run.getProvider()).isEqualTo("UNKNOWN");
        assertThat(run.getLastSuccessAt()).isNull();
    }

    @Test
    void mapsUpstreamExceptionsToStableCodes() {
        assertThat(SyncRunTracker.errorCode(
                new ResourceAccessException("io", new SocketTimeoutException("read timed out"))))
                .isEqualTo("UPSTREAM_TIMEOUT");
        assertThat(SyncRunTracker.errorCode(new ResourceAccessException("io")))
                .isEqualTo("UPSTREAM_IO");
        assertThat(SyncRunTracker.errorCode(HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE, "Unavailable", HttpHeaders.EMPTY, new byte[0], null)))
                .isEqualTo("UPSTREAM_HTTP_503");
        assertThat(SyncRunTracker.errorCode(new IllegalStateException("secret")))
                .isEqualTo("PROVIDER_ERROR");
    }

    @Test
    void prunesRowsOlderThanRetentionAndBeyondMaxRows() {
        SyncRunTracker tracker = new SyncRunTracker(jdbc, Duration.ofDays(30), 3);

        tracker.recordSuccess("WEATHER", "MOCK", Instant.now().minus(Duration.ofDays(40)), 5, 1);
        assertThat(tracker.recent(10)).isEmpty();

        for (int index = 0; index < 5; index += 1) {
            tracker.recordSuccess("NOTAM", "MOCK", Instant.now().minusSeconds(10 - index), 5, 1);
        }

        List<OpsSyncRun> runs = tracker.recent(10);
        assertThat(runs).hasSize(3);
        assertThat(runs).allSatisfy(run -> {
            assertThat(run.getDataset()).isEqualTo(OpsSyncRun.DatasetEnum.NOTAM);
            assertThat(run.getFetched()).isEqualTo(1);
        });
    }
}
