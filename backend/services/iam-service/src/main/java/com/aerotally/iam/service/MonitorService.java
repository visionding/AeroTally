package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.iam.client.MonitorOpsClient;
import com.aerotally.iam.client.ServiceHealthClient;
import com.aerotally.iam.generated.model.ApiUsageRow;
import com.aerotally.iam.generated.model.CalcFailure;
import com.aerotally.iam.generated.model.CalcStats;
import com.aerotally.iam.generated.model.DashboardKpis;
import com.aerotally.iam.generated.model.DashboardSummary;
import com.aerotally.iam.generated.model.DashboardSummaryResult;
import com.aerotally.iam.generated.model.MonitorApiUsage;
import com.aerotally.iam.generated.model.MonitorApiUsageResult;
import com.aerotally.iam.generated.model.MonitorCalcTasks;
import com.aerotally.iam.generated.model.MonitorCalcTasksResult;
import com.aerotally.iam.generated.model.MonitorCycle;
import com.aerotally.iam.generated.model.MonitorCycleCounts;
import com.aerotally.iam.generated.model.MonitorJobList;
import com.aerotally.iam.generated.model.MonitorJobsResult;
import com.aerotally.iam.generated.model.MonitorOverview;
import com.aerotally.iam.generated.model.MonitorOverviewResult;
import com.aerotally.iam.generated.model.MonitorServiceList;
import com.aerotally.iam.generated.model.MonitorServicesResult;
import com.aerotally.iam.generated.model.ServiceHealth;
import com.aerotally.iam.generated.model.SyncJob;
import com.aerotally.iam.generated.model.UsageSummary;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Platform monitor and dashboard BFF: aggregates IAM's own tenant/usage tables, audit events,
 * internal ops endpoints of other services and Actuator health probes. Upstream failures degrade
 * individual blocks rather than returning 500.
 */
@Service
public class MonitorService {

    private static final String TENANT_ID_PREFIX = "tn";
    private static final int MAX_RANGE_DAYS = 366;
    private static final int MAX_USAGE_ROWS = 100;

    private final NamedParameterJdbcTemplate jdbc;
    private final AuditLogService auditLogService;
    private final MonitorOpsClient opsClient;
    private final ServiceHealthClient healthClient;

    public MonitorService(NamedParameterJdbcTemplate jdbc,
                          AuditLogService auditLogService,
                          MonitorOpsClient opsClient,
                          ServiceHealthClient healthClient) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
        this.opsClient = opsClient;
        this.healthClient = healthClient;
    }

    public DashboardSummaryResult dashboardSummary() {
        OffsetDateTime now = now();
        TimeRange day = new TimeRange(now.minus(Duration.ofHours(24)), now);
        TenantMetrics metrics = tenantMetrics();
        MonitorOpsClient.CalcStatsData calc = opsClient.fetchCalcStats(day.from(), day.to());
        MonitorOpsClient.SyncRunsData syncRuns = opsClient.fetchSyncRuns(5);
        MonitorOpsClient.CycleData cycle = opsClient.fetchCycle();
        List<ServiceHealth> services = probeServices();

        List<String> degraded = new ArrayList<>();
        if (!calc.available()) {
            degraded.add("CALC_STATS");
        }
        if (!syncRuns.available()) {
            degraded.add("SYNC_RUNS");
        }
        if (!cycle.available()) {
            degraded.add("AIRAC");
        }

        DashboardKpis kpis = new DashboardKpis()
                .tenantsTotal(metrics.tenantsTotal())
                .tenantsActive(metrics.tenantsActive())
                .usersActive(metrics.usersActive())
                .calcUsedThisMonth(metrics.calcUsed())
                .calcQuotaThisMonth(metrics.calcQuota())
                .calcSucceeded24h(calc.succeeded())
                .calcFailed24h(calc.failed())
                .calcFailureRate24h(calc.failureRate())
                .calcP95DurationMs24h(calc.p95DurationMs());

        DashboardSummary summary = new DashboardSummary()
                .generatedAt(now)
                .kpis(kpis)
                .services(services)
                .recentJobs(syncRuns.items().stream().limit(5).map(MonitorService::toSyncJob).toList())
                .recentAudit(auditLogService.recentEntries(5))
                .degradedSections(degraded);
        if (cycle.available()) {
            summary.activeCycle(toCycle(cycle));
        }
        return new DashboardSummaryResult()
                .code("OK")
                .message("success")
                .data(summary)
                .traceId(TraceContext.currentTraceId());
    }

    public MonitorOverviewResult overview() {
        OffsetDateTime now = now();
        OffsetDateTime monthStart = now.withDayOfMonth(1).toLocalDate()
                .atStartOfDay(ZoneOffset.UTC).toOffsetDateTime();
        TenantMetrics metrics = tenantMetrics();
        MonitorOpsClient.CalcStatsData calc24h = opsClient.fetchCalcStats(now.minus(Duration.ofHours(24)), now);
        MonitorOpsClient.CalcStatsData calcMonth = opsClient.fetchCalcStats(monthStart, now);
        MonitorOpsClient.CycleData cycle = opsClient.fetchCycle();
        List<ServiceHealth> services = probeServices();

        List<String> degraded = new ArrayList<>();
        if (!calc24h.available() || !calcMonth.available()) {
            degraded.add("CALC_STATS");
        }
        if (!cycle.available()) {
            degraded.add("AIRAC");
        }

        MonitorOverview overview = new MonitorOverview()
                .generatedAt(now)
                .calc24h(toCalcStats(calc24h))
                .calcThisMonth(toCalcStats(calcMonth))
                .usage(new UsageSummary()
                        .calcUsedThisMonth(metrics.calcUsed())
                        .calcQuotaThisMonth(metrics.calcQuota())
                        .utilizationPct(utilizationPct(metrics.calcUsed(), metrics.calcQuota()))
                        .tenantsActive(metrics.tenantsActive())
                        .usersActive(metrics.usersActive()))
                .services(services)
                .degradedSections(degraded);
        if (cycle.available()) {
            overview.activeCycle(toCycle(cycle));
        }
        return new MonitorOverviewResult()
                .code("OK")
                .message("success")
                .data(overview)
                .traceId(TraceContext.currentTraceId());
    }

    public MonitorServicesResult services() {
        MonitorServiceList data = new MonitorServiceList()
                .generatedAt(now())
                .items(probeServices());
        return new MonitorServicesResult()
                .code("OK")
                .message("success")
                .data(data)
                .traceId(TraceContext.currentTraceId());
    }

    public MonitorJobsResult jobs(Integer limit) {
        int effectiveLimit = limit == null ? 20 : limit;
        if (effectiveLimit < 1 || effectiveLimit > 50) {
            throw ApiException.validation("limit", "limit 必须在 1..50 之间");
        }
        MonitorOpsClient.SyncRunsData runs = opsClient.fetchSyncRuns(effectiveLimit);
        MonitorJobList data = new MonitorJobList()
                .generatedAt(now())
                .items(runs.items().stream().limit(effectiveLimit).map(MonitorService::toSyncJob).toList())
                .degraded(!runs.available());
        return new MonitorJobsResult()
                .code("OK")
                .message("success")
                .data(data)
                .traceId(TraceContext.currentTraceId());
    }

    public MonitorCalcTasksResult calcTasks(OffsetDateTime rawFrom, OffsetDateTime rawTo) {
        TimeRange range = resolveRange(rawFrom, rawTo, Duration.ofHours(24));
        MonitorOpsClient.CalcStatsData calc = opsClient.fetchCalcStats(range.from(), range.to());
        MonitorCalcTasks data = new MonitorCalcTasks()
                .from(range.from())
                .to(range.to())
                .queued(calc.queued())
                .running(calc.running())
                .succeeded(calc.succeeded())
                .failed(calc.failed())
                .failureRate(calc.failureRate())
                .p95DurationMs(calc.p95DurationMs())
                .failures(calc.failures().stream().map(MonitorService::toCalcFailure).toList())
                .degraded(!calc.available());
        return new MonitorCalcTasksResult()
                .code("OK")
                .message("success")
                .data(data)
                .traceId(TraceContext.currentTraceId());
    }

    public MonitorApiUsageResult apiUsage(OffsetDateTime rawFrom, OffsetDateTime rawTo, String rawGroupBy) {
        TimeRange range = resolveRange(rawFrom, rawTo, Duration.ofDays(7));
        MonitorApiUsage.GroupByEnum groupBy = parseGroupBy(rawGroupBy);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", range.from())
                .addValue("to", range.to());
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= :from AND created_at <= :to",
                params, Long.class);
        List<ApiUsageRow> rows = groupBy == MonitorApiUsage.GroupByEnum.DAY
                ? dayUsage(params)
                : tenantUsage(params);
        MonitorApiUsage data = new MonitorApiUsage()
                .from(range.from())
                .to(range.to())
                .groupBy(groupBy)
                .total(total == null ? 0L : total)
                .items(rows);
        return new MonitorApiUsageResult()
                .code("OK")
                .message("success")
                .data(data)
                .traceId(TraceContext.currentTraceId());
    }

    private List<ApiUsageRow> tenantUsage(MapSqlParameterSource range) {
        String sql = "SELECT a.tenant_id, t.name AS tenant_name, COUNT(*) AS cnt "
                + "FROM audit_log a LEFT JOIN tenant t ON t.id = a.tenant_id "
                + "WHERE a.created_at >= :from AND a.created_at <= :to "
                + "GROUP BY a.tenant_id, t.name ORDER BY cnt DESC LIMIT " + MAX_USAGE_ROWS;
        return jdbc.query(sql, range, (rs, rowNum) -> {
            long tenantValue = rs.getLong("tenant_id");
            boolean system = rs.wasNull();
            ApiUsageRow row = new ApiUsageRow()
                    .key(system ? "system" : PublicId.encode(TENANT_ID_PREFIX, tenantValue))
                    .label(system ? "平台" : orDefault(rs.getString("tenant_name"), "未知租户"))
                    .count(rs.getLong("cnt"));
            if (!system) {
                row.tenantId(PublicId.encode(TENANT_ID_PREFIX, tenantValue));
            }
            return row;
        });
    }

    private List<ApiUsageRow> dayUsage(MapSqlParameterSource range) {
        String sql = "SELECT CAST(a.created_at AS DATE) AS usage_day, COUNT(*) AS cnt "
                + "FROM audit_log a WHERE a.created_at >= :from AND a.created_at <= :to "
                + "GROUP BY CAST(a.created_at AS DATE) ORDER BY usage_day";
        return jdbc.query(sql, range, (rs, rowNum) -> {
            LocalDate date = rs.getDate("usage_day").toLocalDate();
            return new ApiUsageRow()
                    .key(date.toString())
                    .label(date.toString())
                    .date(date)
                    .count(rs.getLong("cnt"));
        });
    }

    private TenantMetrics tenantMetrics() {
        Long tenantsTotal = jdbc.queryForObject("SELECT COUNT(*) FROM tenant", new MapSqlParameterSource(), Long.class);
        Long tenantsActive = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tenant WHERE status = 'ACTIVE'", new MapSqlParameterSource(), Long.class);
        Long usersActive = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT tm.user_id) FROM tenant_member tm "
                        + "JOIN user_account u ON u.id = tm.user_id "
                        + "WHERE tm.status = 'ACTIVE' AND u.status = 'ACTIVE'",
                new MapSqlParameterSource(), Long.class);
        UsageTotals usage = jdbc.queryForObject(
                "SELECT COALESCE(SUM(ts.used_calc_count), 0) AS used, "
                        + "COALESCE(SUM(COALESCE(ts.quota_override, p.calc_quota)), 0) AS quota "
                        + "FROM tenant_subscription ts JOIN subscription_plan p ON p.id = ts.plan_id "
                        + "WHERE ts.status = 'ACTIVE'",
                new MapSqlParameterSource(),
                (rs, rowNum) -> new UsageTotals(rs.getLong("used"), rs.getLong("quota")));
        return new TenantMetrics(
                toInt(tenantsTotal), toInt(tenantsActive), toInt(usersActive),
                usage == null ? 0 : toInt(usage.used()),
                usage == null ? 0 : toInt(usage.quota()));
    }

    private List<ServiceHealth> probeServices() {
        return healthClient.probeAll().stream()
                .map(item -> new ServiceHealth()
                        .name(item.name())
                        .status(ServiceHealth.StatusEnum.fromValue(item.status()))
                        .latencyMs(item.latencyMs())
                        .checkedAt(item.checkedAt())
                        .detail(item.detail()))
                .toList();
    }

    private static TimeRange resolveRange(OffsetDateTime rawFrom, OffsetDateTime rawTo, Duration defaultRange) {
        OffsetDateTime to = rawTo == null ? now() : rawTo.withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime from = rawFrom == null ? to.minus(defaultRange) : rawFrom.withOffsetSameInstant(ZoneOffset.UTC);
        if (!from.isBefore(to)) {
            throw ApiException.validation("from", "开始时间必须早于结束时间");
        }
        if (Duration.between(from, to).compareTo(Duration.ofDays(MAX_RANGE_DAYS)) > 0) {
            throw ApiException.validation("from", "时间范围不能超过 " + MAX_RANGE_DAYS + " 天");
        }
        return new TimeRange(from, to);
    }

    private static MonitorApiUsage.GroupByEnum parseGroupBy(String raw) {
        if (raw == null || raw.isBlank()) {
            return MonitorApiUsage.GroupByEnum.TENANT;
        }
        String normalized = raw.trim().toUpperCase();
        try {
            return MonitorApiUsage.GroupByEnum.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("groupBy", "groupBy 必须为 TENANT 或 DAY");
        }
    }

    private static CalcStats toCalcStats(MonitorOpsClient.CalcStatsData data) {
        return new CalcStats()
                .from(data.from())
                .to(data.to())
                .succeeded(data.succeeded())
                .failed(data.failed())
                .failureRate(data.failureRate())
                .p95DurationMs(data.p95DurationMs());
    }

    private static CalcFailure toCalcFailure(MonitorOpsClient.CalcFailureData data) {
        CalcFailure failure = new CalcFailure()
                .errorCode(data.errorCode())
                .message(data.message())
                .occurredAt(data.occurredAt());
        if (data.planId() != null) {
            failure.planId(data.planId());
        }
        if (data.planNo() != null) {
            failure.planNo(data.planNo());
        }
        if (data.traceId() != null) {
            failure.traceId(data.traceId());
        }
        return failure;
    }

    private static SyncJob toSyncJob(MonitorOpsClient.SyncJobData data) {
        SyncJob job = new SyncJob()
                .id(data.id())
                .dataset(SyncJob.DatasetEnum.fromValue(data.dataset()))
                .provider(data.provider())
                .status(SyncJob.StatusEnum.fromValue(data.status()))
                .startedAt(data.startedAt())
                .fetched(data.fetched())
                .upserted(data.upserted())
                .failed(data.failed());
        if (data.lastSuccessAt() != null) {
            job.lastSuccessAt(data.lastSuccessAt());
        }
        if (data.finishedAt() != null) {
            job.finishedAt(data.finishedAt());
        }
        if (data.durationMs() != null) {
            job.durationMs(data.durationMs());
        }
        return job;
    }

    private static MonitorCycle toCycle(MonitorOpsClient.CycleData data) {
        MonitorOpsClient.CycleCountsData counts = data.counts();
        MonitorCycle cycle = new MonitorCycle().counts(new MonitorCycleCounts()
                .airports(counts.airports())
                .runways(counts.runways())
                .waypoints(counts.waypoints())
                .airways(counts.airways())
                .aircraftTypes(counts.aircraftTypes())
                .fuelPolicies(counts.fuelPolicies()));
        if (data.airacCode() != null) {
            cycle.airacCode(data.airacCode());
        }
        if (data.effectiveFrom() != null) {
            cycle.effectiveFrom(data.effectiveFrom());
        }
        if (data.effectiveTo() != null) {
            cycle.effectiveTo(data.effectiveTo());
        }
        if (data.status() != null) {
            cycle.status(data.status());
        }
        if (data.publishedAt() != null) {
            cycle.publishedAt(data.publishedAt());
        }
        return cycle;
    }

    private static double utilizationPct(int used, int quota) {
        if (quota <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(used)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(quota), 1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private static int toInt(Long value) {
        if (value == null) {
            return 0;
        }
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : value.intValue();
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private record TimeRange(OffsetDateTime from, OffsetDateTime to) {
    }

    private record TenantMetrics(int tenantsTotal, int tenantsActive, int usersActive,
                                 int calcUsed, int calcQuota) {
    }

    private record UsageTotals(long used, long quota) {
    }
}
