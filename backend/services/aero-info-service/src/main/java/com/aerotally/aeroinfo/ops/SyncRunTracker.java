package com.aerotally.aeroinfo.ops;

import com.aerotally.aeroinfo.generated.model.OpsSyncRun;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Persistent ledger of provider pulls for the monitor BFF. Providers are request-driven in the
 * current architecture, so each pull is one {@code sync_run} row; history survives restarts.
 * Retention is bounded in code (90 days and 10,000 newest rows) and only stable error categories
 * are persisted, never raw upstream exception messages.
 */
@Component
public class SyncRunTracker {

    static final Duration DEFAULT_RETENTION = Duration.ofDays(90);
    static final int DEFAULT_MAX_ROWS = 10_000;

    private static final String INSERT_SQL = """
            INSERT INTO sync_run (public_id, provider, dataset, started_at, finished_at, duration_ms,
                                  status, fetched, upserted, failed, error_code)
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
    private static final String DELETE_EXPIRED_SQL = "DELETE FROM sync_run WHERE started_at < ?";
    private static final String DELETE_EXCESS_SQL = """
            DELETE FROM sync_run
            WHERE id NOT IN (SELECT id FROM sync_run ORDER BY id DESC LIMIT ?)
            """;

    private final JdbcTemplate jdbc;
    private final Duration retention;
    private final int maxRows;

    @Autowired
    public SyncRunTracker(JdbcTemplate jdbc) {
        this(jdbc, DEFAULT_RETENTION, DEFAULT_MAX_ROWS);
    }

    SyncRunTracker(JdbcTemplate jdbc, Duration retention, int maxRows) {
        if (maxRows < 1) {
            throw new IllegalArgumentException("maxRows must be >= 1");
        }
        this.jdbc = jdbc;
        this.retention = retention;
        this.maxRows = maxRows;
    }

    public <T> T track(String dataset, String provider, Supplier<T> call, ToIntFunction<T> fetchedCount) {
        Instant startedAt = Instant.now();
        long startedNanos = System.nanoTime();
        try {
            T result = call.get();
            record(dataset, provider, "SUCCESS", startedAt, elapsedMs(startedNanos), fetchedCount.applyAsInt(result), 0, null);
            return result;
        } catch (RuntimeException ex) {
            record(dataset, provider, "FAILED", startedAt, elapsedMs(startedNanos), 0, 1, errorCode(ex));
            throw ex;
        }
    }

    public void recordSuccess(String dataset, String provider, Instant startedAt, long durationMs, int fetched) {
        record(dataset, provider, "SUCCESS", startedAt, durationMs, fetched, 0, null);
    }

    public void recordFailure(String dataset, String provider, Instant startedAt, long durationMs, int failed) {
        record(dataset, provider, "FAILED", startedAt, durationMs, 0, failed, "UPSTREAM_ERROR");
    }

    public void recordFailure(String dataset, String provider, Instant startedAt, long durationMs,
                              int failed, RuntimeException error) {
        record(dataset, provider, "FAILED", startedAt, durationMs, 0, failed,
                error == null ? "UPSTREAM_ERROR" : errorCode(error));
    }

    public List<OpsSyncRun> recent(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return jdbc.query(SELECT_RECENT_SQL, (rs, rowNum) -> {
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
    }

    static String errorCode(RuntimeException error) {
        if (error instanceof RestClientResponseException response) {
            return "UPSTREAM_HTTP_" + response.getStatusCode().value();
        }
        if (error instanceof ResourceAccessException access) {
            for (Throwable cause = access; cause != null; cause = cause.getCause()) {
                if (cause instanceof SocketTimeoutException) {
                    return "UPSTREAM_TIMEOUT";
                }
            }
            return "UPSTREAM_IO";
        }
        if (error instanceof RestClientException) {
            return "UPSTREAM_ERROR";
        }
        return "PROVIDER_ERROR";
    }

    private void record(String dataset, String provider, String status, Instant startedAt,
                        long durationMs, int fetched, int failed, String errorCode) {
        // PostgreSQL timestamptz and H2 TIMESTAMP WITH TIME ZONE store microseconds; truncate so
        // what is read back always matches what was written across platforms and JDK clocks.
        Instant normalizedStart = startedAt.truncatedTo(ChronoUnit.MICROS);
        Instant finishedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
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
            ps.setTimestamp(4, Timestamp.from(normalizedStart));
            ps.setTimestamp(5, Timestamp.from(finishedAt));
            ps.setInt(6, duration);
            ps.setString(7, statusValue);
            ps.setInt(8, fetched);
            ps.setInt(9, 0);
            ps.setInt(10, failed);
            ps.setString(11, errorCode);
            return ps;
        }, keyHolder);
        Number key = extractGeneratedId(keyHolder);
        if (key == null) {
            throw new IllegalStateException("sync_run id was not generated");
        }
        jdbc.update("UPDATE sync_run SET public_id = ? WHERE id = ?", "sr_" + key.longValue(), key.longValue());
        prune(finishedAt);
    }

    private void prune(Instant now) {
        jdbc.update(DELETE_EXPIRED_SQL, Timestamp.from(now.minus(retention)));
        jdbc.update(DELETE_EXCESS_SQL, maxRows);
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

    private static long elapsedMs(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
