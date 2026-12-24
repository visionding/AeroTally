package com.aerotally.aeroinfo.ops;

import com.aerotally.aeroinfo.generated.model.OpsSyncRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.time.Instant;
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
        Instant startedAt = Instant.now().minusSeconds(30);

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
        assertThat(runs.get(2).getStartedAt().toInstant()).isEqualTo(startedAt);
        assertThat(runs.get(2).getDurationMs()).isEqualTo(15);
        assertThat(runs.get(2).getFetched()).isEqualTo(3);
        assertThat(runs.get(2).getLastSuccessAt()).isNotNull();

        String errorMsg = jdbc.queryForObject(
                "SELECT error_msg FROM sync_run WHERE status = 'FAILED'", String.class);
        assertThat(errorMsg).isEqualTo("upstream timeout");

        assertThat(reader.recent(1)).hasSize(1);
        assertThat(reader.recent(0)).isEmpty();
        assertThat(reader.recent(-1)).isEmpty();
    }

    @Test
    void truncatesLongErrorMessagesAndDefaultsBlankProvider() {
        SyncRunTracker tracker = new SyncRunTracker(jdbc);
        String longMessage = "x".repeat(700);
        assertThatThrownBy(() -> tracker.track("WEATHER", " ", () -> {
            throw new IllegalStateException(longMessage);
        }, value -> 0)).isInstanceOf(IllegalStateException.class);

        String stored = jdbc.queryForObject(
                "SELECT error_msg FROM sync_run WHERE status = 'FAILED'", String.class);
        assertThat(stored).hasSize(500);

        OpsSyncRun run = tracker.recent(1).get(0);
        assertThat(run.getProvider()).isEqualTo("UNKNOWN");
        assertThat(run.getLastSuccessAt()).isNull();
    }
}
