package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.flightplan.generated.model.OpsCalcFailure;
import com.aerotally.flightplan.generated.model.OpsCalcStats;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only calculation statistics for the IAM monitor BFF.
 * Queued/running counts come from async calc_job rows created in the range; successful runs come from
 * immutable plan snapshots (with duration_ms); failures come from calc_failure (including failed async jobs).
 */
@Service
public class OpsCalcStatsService {

    private static final int FAILURE_LIMIT = 20;
    private static final String PLAN_ID_PREFIX = "fp";

    private final NamedParameterJdbcTemplate jdbc;

    public OpsCalcStatsService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public OpsCalcStats getStats(OffsetDateTime rawFrom, OffsetDateTime rawTo) {
        OffsetDateTime to = rawTo == null ? OffsetDateTime.now(ZoneOffset.UTC) : rawTo.withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime from = rawFrom == null ? to.minus(Duration.ofHours(24)) : rawFrom.withOffsetSameInstant(ZoneOffset.UTC);
        if (!from.isBefore(to)) {
            throw ApiException.validation("from", "开始时间必须早于结束时间");
        }
        if (Duration.between(from, to).toDays() > 366) {
            throw ApiException.validation("from", "时间范围不能超过 366 天");
        }

        MapSqlParameterSource range = new MapSqlParameterSource()
                .addValue("from", from)
                .addValue("to", to);
        Long queued = jdbc.queryForObject(
                "SELECT COUNT(*) FROM calc_job WHERE status = 'QUEUED' "
                        + "AND created_at >= :from AND created_at <= :to",
                range, Long.class);
        Long running = jdbc.queryForObject(
                "SELECT COUNT(*) FROM calc_job WHERE status = 'RUNNING' "
                        + "AND created_at >= :from AND created_at <= :to",
                range, Long.class);
        Long succeeded = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flight_plan_snapshot WHERE calculated_at >= :from AND calculated_at <= :to",
                range, Long.class);
        Long failed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM calc_failure WHERE occurred_at >= :from AND occurred_at <= :to",
                range, Long.class);
        long succeededCount = succeeded == null ? 0 : succeeded;
        long failedCount = failed == null ? 0 : failed;

        List<Long> durations = jdbc.queryForList(
                "SELECT duration_ms FROM flight_plan_snapshot "
                        + "WHERE calculated_at >= :from AND calculated_at <= :to AND duration_ms IS NOT NULL "
                        + "ORDER BY duration_ms",
                range, Long.class);

        MapSqlParameterSource listParams = new MapSqlParameterSource()
                .addValue("from", from)
                .addValue("to", to)
                .addValue("limit", FAILURE_LIMIT);
        List<OpsCalcFailure> failures = jdbc.query(
                "SELECT plan_id, plan_no, error_code, message, trace_id, occurred_at "
                        + "FROM calc_failure WHERE occurred_at >= :from AND occurred_at <= :to "
                        + "ORDER BY occurred_at DESC, id DESC LIMIT :limit",
                listParams, (rs, rowNum) -> mapFailure(rs));

        return new OpsCalcStats()
                .from(from)
                .to(to)
                .queued(queued == null ? 0 : queued.intValue())
                .running(running == null ? 0 : running.intValue())
                .succeeded((int) succeededCount)
                .failed((int) failedCount)
                .failureRate(failureRate(succeededCount, failedCount))
                .p95DurationMs(p95(durations))
                .failures(failures);
    }

    static double failureRate(long succeeded, long failed) {
        long total = succeeded + failed;
        if (total == 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(failed)
                .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
                .doubleValue();
    }

    static int p95(List<Long> sortedDurations) {
        if (sortedDurations == null || sortedDurations.isEmpty()) {
            return 0;
        }
        int index = (int) Math.ceil(sortedDurations.size() * 0.95) - 1;
        int clamped = Math.max(0, Math.min(index, sortedDurations.size() - 1));
        long value = sortedDurations.get(clamped);
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    private static OpsCalcFailure mapFailure(ResultSet rs) throws SQLException {
        OpsCalcFailure failure = new OpsCalcFailure()
                .errorCode(rs.getString("error_code"))
                .message(rs.getString("message"))
                .traceId(rs.getString("trace_id"))
                .occurredAt(rs.getObject("occurred_at", OffsetDateTime.class));
        long planId = rs.getLong("plan_id");
        if (!rs.wasNull()) {
            failure.planId(PublicId.encode(PLAN_ID_PREFIX, planId));
        }
        String planNo = rs.getString("plan_no");
        if (planNo != null) {
            failure.planNo(planNo);
        }
        return failure;
    }
}
