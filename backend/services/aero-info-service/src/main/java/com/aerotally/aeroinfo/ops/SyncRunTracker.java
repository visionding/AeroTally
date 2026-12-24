package com.aerotally.aeroinfo.ops;

import com.aerotally.aeroinfo.generated.model.OpsSyncRun;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Persistent ledger of provider pulls for the monitor BFF. Providers are request-driven in the
 * current architecture, so each pull is one {@code sync_run} row; history survives restarts.
 */
@Component
public class SyncRunTracker {

    private static final int MAX_ERROR_LENGTH = 500;
    private static final String INSERT_SQL = """
            INSERT INTO sync_run (public_id, provider, dataset, started_at, finished_at, duration_ms,
                                  status, fetched, upserted, failed, error_msg)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;
    private static final String SELECT_RECENT_SQL = """
            SELECT r.id, r.public_id, r.dataset, r.provider, r.status, r.started_at, r.finished_at,
                   r.duration_ms, r.fetched, r.upserted, r.failed,
                   (SELECT MAX(s.finished_at) FROM sync_run s
                    WHERE s.dataset = r.dataset AND s.status = 'SUCCESS' AND s.id <= r.id) AS last_success_at
            FROM sync_run r
            ORDER BY r.started_at DESC, r.id DESC
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public SyncRunTracker(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public <T> T track(String dataset, String provider, Supplier<T> call, ToIntFunction<T> fetchedCount) {
        Instant startedAt = Instant.now();
        long startedNanos = System.nanoTime();
        try {
            T result = call.get();
            record(dataset, provider, "SUCCESS", startedAt, elapsedMs(startedNanos), fetchedCount.applyAsInt(result), 0, null);
            return result;
        } catch (RuntimeException ex) {
            record(dataset, provider, "FAILED", startedAt, elapsedMs(startedNanos), 0, 1, ex.getMessage());
            throw ex;
        }
    }

    public void recordSuccess(String dataset, String provider, Instant startedAt, long durationMs, int fetched) {
        record(dataset, provider, "SUCCESS", startedAt, durationMs, fetched, 0, null);
    }

    public void recordFailure(String dataset, String provider, Instant startedAt, long durationMs, int failed) {
        record(dataset, provider, "FAILED", startedAt, durationMs, 0, failed, null);
    }

    public List<OpsSyncRun> recent(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<OpsSyncRun> runs = jdbc.query(SELECT_RECENT_SQL, (rs, rowNum) -> {
            OpsSyncRun run = new OpsSyncRun()
                    .id(rs.getString("public_id"))
                    .dataset(OpsSyncRun.DatasetEnum.fromValue(rs.getString("dataset")))
                    .provider(rs.getString("provider"))
                    .status(OpsSyncRun.StatusEnum.fromValue(rs.getString("status")))
                    .startedAt(toOffset(rs.getObject("started_at", OffsetDateTime.class).toInstant()))
                    .finishedAt(toOffset(rs.getObject("finished_at", OffsetDateTime.class).toInstant()))
                    .durationMs(rs.getInt("duration_ms"))
                    .fetched(rs.getInt("fetched"))
                    .upserted(rs.getInt("upserted"))
                    .failed(rs.getInt("failed"));
            OffsetDateTime lastSuccess = rs.getObject("last_success_at", OffsetDateTime.class);
            if (lastSuccess != null) {
                run.lastSuccessAt(toOffset(lastSuccess.toInstant()));
            }
            return run;
        }, limit);
        return new ArrayList<>(runs);
    }

    private void record(String dataset, String provider, String status, Instant startedAt,
                        long durationMs, int fetched, int failed, String errorMsg) {
        Instant finishedAt = Instant.now();
        String datasetValue = OpsSyncRun.DatasetEnum.fromValue(dataset).getValue();
        String statusValue = OpsSyncRun.StatusEnum.fromValue(status).getValue();
        String providerValue = provider == null || provider.isBlank() ? "UNKNOWN" : provider;
        int duration = (int) Math.min(Math.max(0L, durationMs), Integer.MAX_VALUE);
        String tempPublicId = "tmp_" + UUID.randomUUID();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(INSERT_SQL, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, tempPublicId);
            ps.setString(2, providerValue);
            ps.setString(3, datasetValue);
            ps.setTimestamp(4, Timestamp.from(startedAt));
            ps.setTimestamp(5, Timestamp.from(finishedAt));
            ps.setInt(6, duration);
            ps.setString(7, statusValue);
            ps.setInt(8, fetched);
            ps.setInt(9, 0);
            ps.setInt(10, failed);
            ps.setString(11, truncate(errorMsg));
            return ps;
        }, keyHolder);
        Number key = extractGeneratedId(keyHolder);
        if (key == null) {
            throw new IllegalStateException("sync_run id was not generated");
        }
        jdbc.update("UPDATE sync_run SET public_id = ? WHERE id = ?", "sr_" + key.longValue(), key.longValue());
    }

    private static Number extractGeneratedId(KeyHolder keyHolder) {
        Map<String, Object> keys = keyHolder.getKeys();
        if (keys == null || keys.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, Object> entry : keys.entrySet()) {
            if ("id".equalsIgnoreCase(entry.getKey()) && entry.getValue() instanceof Number number) {
                return number;
            }
        }
        if (keys.size() == 1 && keys.values().iterator().next() instanceof Number number) {
            return number;
        }
        return null;
    }

    private static String truncate(String value) {
        if (value == null || value.length() <= MAX_ERROR_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_ERROR_LENGTH);
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
