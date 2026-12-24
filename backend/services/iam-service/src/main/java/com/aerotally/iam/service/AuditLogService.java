package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.generated.model.AuditLogEntry;
import com.aerotally.iam.generated.model.AuditLogPage;
import com.aerotally.iam.generated.model.AuditLogPageResult;
import com.aerotally.iam.generated.model.AuditLogResult;
import com.aerotally.iam.generated.model.AuditLogSearchRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Audit log writer and query/export service. Audit writes are best-effort so that an audit
 * storage hiccup never blocks login or business operations; sensitive values are never logged.
 */
@Service
public class AuditLogService {

    public static final String RESULT_SUCCESS = "SUCCESS";
    public static final String RESULT_FAILURE = "FAILURE";
    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    private static final String AUDIT_ID_PREFIX = "aud";
    private static final String TENANT_ID_PREFIX = "tn";
    private static final String USER_ID_PREFIX = "usr";
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_PAGE = 10000;
    private static final int MAX_EXPORT_ROWS = 10000;
    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC);

    private static final String SELECT_COLUMNS = """
            SELECT a.id,
                   a.tenant_id,
                   t.code AS tenant_code,
                   t.name AS tenant_name,
                   a.actor_id,
                   u.email AS actor_email,
                   u.display_name AS actor_name,
                   a.action,
                   a.resource_type,
                   a.resource_id,
                   a.result,
                   a.trace_id,
                   CAST(a.detail AS VARCHAR) AS detail,
                   a.created_at
            FROM audit_log a
            LEFT JOIN tenant t ON t.id = a.tenant_id
            LEFT JOIN user_account u ON u.id = a.actor_id
            """;

    private static final String FROM_WHERE = " FROM audit_log a "
            + "LEFT JOIN tenant t ON t.id = a.tenant_id "
            + "LEFT JOIN user_account u ON u.id = a.actor_id ";

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final boolean postgres;

    public AuditLogService(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper, DataSource dataSource) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.postgres = detectPostgres(dataSource);
    }

    public void record(Long tenantId, Long actorId, String action, String resourceType,
                       String resourceId, String result, Map<String, Object> detail) {
        try {
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("tenantId", tenantId)
                    .addValue("actorId", actorId)
                    .addValue("action", truncate(action == null || action.isBlank() ? "unknown" : action, 64))
                    .addValue("resourceType", truncate(resourceType, 64))
                    .addValue("resourceId", truncate(resourceId, 64))
                    .addValue("result", RESULT_FAILURE.equals(result) ? RESULT_FAILURE : RESULT_SUCCESS)
                    .addValue("detail", writeJson(detail))
                    .addValue("traceId", truncate(TraceContext.currentTraceId(), 64))
                    .addValue("createdAt", OffsetDateTime.now(ZoneOffset.UTC));
            String detailParam = postgres ? "CAST(:detail AS jsonb)" : ":detail";
            String sql = "INSERT INTO audit_log (tenant_id, actor_id, action, resource_type, resource_id, "
                    + "result, detail, trace_id, created_at) VALUES (:tenantId, :actorId, :action, "
                    + ":resourceType, :resourceId, :result, " + detailParam + ", :traceId, :createdAt)";
            jdbc.update(sql, params);
        } catch (RuntimeException ex) {
            log.warn("Failed to write audit log action={}: {}", action, ex.getClass().getSimpleName());
        }
    }

    /**
     * Idempotent insert for events received from {@code at-audit-event}; duplicate eventIds are ignored.
     *
     * @return true when a new row was inserted
     */
    public boolean recordEvent(String eventId, Long tenantId, Long actorId, String action, String resourceType,
                               String resourceId, String result, Map<String, Object> detail, String traceId,
                               OffsetDateTime createdAt) {
        if (eventId == null || eventId.isBlank()) {
            return false;
        }
        String normalizedEventId = truncate(eventId, 64);
        try {
            Integer existing = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM audit_log WHERE event_id = :eventId",
                    new MapSqlParameterSource().addValue("eventId", normalizedEventId), Integer.class);
            if (existing != null && existing > 0) {
                return false;
            }
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("eventId", normalizedEventId)
                    .addValue("tenantId", tenantId)
                    .addValue("actorId", actorId)
                    .addValue("action", truncate(action == null || action.isBlank() ? "unknown" : action, 64))
                    .addValue("resourceType", truncate(resourceType, 64))
                    .addValue("resourceId", truncate(resourceId, 64))
                    .addValue("result", RESULT_FAILURE.equals(result) ? RESULT_FAILURE : RESULT_SUCCESS)
                    .addValue("detail", writeJson(detail))
                    .addValue("traceId", truncate(traceId, 64))
                    .addValue("createdAt", createdAt == null ? OffsetDateTime.now(ZoneOffset.UTC) : createdAt);
            String detailParam = postgres ? "CAST(:detail AS jsonb)" : ":detail";
            String sql = "INSERT INTO audit_log (event_id, tenant_id, actor_id, action, resource_type, resource_id, "
                    + "result, detail, trace_id, created_at) VALUES (:eventId, :tenantId, :actorId, :action, "
                    + ":resourceType, :resourceId, :result, " + detailParam + ", :traceId, :createdAt)";
            jdbc.update(sql, params);
            return true;
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
    }

    public AuditLogPageResult search(AuthUser actor, AuditLogSearchRequest request) {
        QueryParts query = buildQuery(actor, request, false);
        int page = request == null || request.getPage() == null ? 1 : request.getPage();
        int size = request == null || request.getSize() == null ? DEFAULT_SIZE : request.getSize();
        if (page < 1 || page > MAX_PAGE) {
            throw validation("page", "page 必须为 1–10000 的整数");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw validation("size", "size 必须为 1–100 的整数");
        }

        MapSqlParameterSource countParams = new MapSqlParameterSource(query.params());
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE + "WHERE " + query.where(), countParams, Long.class);
        long totalCount = total == null ? 0 : total;

        MapSqlParameterSource listParams = new MapSqlParameterSource(query.params())
                .addValue("limit", size)
                .addValue("offset", (long) (page - 1) * size);
        String sql = SELECT_COLUMNS + "WHERE " + query.where()
                + " ORDER BY a.created_at DESC, a.id DESC LIMIT :limit OFFSET :offset";
        List<AuditLogEntry> items = jdbc.query(sql, listParams, (rs, rowNum) -> mapEntry(rs));

        AuditLogPage data = new AuditLogPage()
                .items(items)
                .page(page)
                .size(size)
                .total(totalCount);
        return new AuditLogPageResult()
                .code("OK")
                .message("success")
                .data(data)
                .traceId(TraceContext.currentTraceId());
    }

    public AuditLogResult get(AuthUser actor, String rawId) {
        long id;
        try {
            id = PublicId.decode(AUDIT_ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw validation("id", "审计日志标识格式无效");
        }
        Long scopeTenant = scopeTenant(actor, null);
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("id", id);
        StringBuilder where = new StringBuilder("a.id = :id");
        if (scopeTenant != null) {
            where.append(" AND a.tenant_id = :scopeTenantId");
            params.addValue("scopeTenantId", scopeTenant);
        }
        List<AuditLogEntry> rows = jdbc.query(SELECT_COLUMNS + "WHERE " + where, params,
                (rs, rowNum) -> mapEntry(rs));
        if (rows.isEmpty()) {
            throw new ApiException(ErrorCode.NOT_FOUND, "审计日志不存在");
        }
        return new AuditLogResult()
                .code("OK")
                .message("success")
                .data(rows.get(0))
                .traceId(TraceContext.currentTraceId());
    }

    /**
     * Latest audit entries across all tenants for the platform dashboard. Caller must enforce monitor:read.
     */
    public List<AuditLogEntry> recentEntries(int limit) {
        int effectiveLimit = Math.max(1, Math.min(limit, 20));
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("limit", effectiveLimit);
        return jdbc.query(SELECT_COLUMNS + "ORDER BY a.created_at DESC, a.id DESC LIMIT :limit",
                params, (rs, rowNum) -> mapEntry(rs));
    }

    public ExportFile exportCsv(AuthUser actor, AuditLogSearchRequest request) {
        QueryParts query = buildQuery(actor, request, true);
        MapSqlParameterSource countParams = new MapSqlParameterSource(query.params());
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM_WHERE + "WHERE " + query.where(), countParams, Long.class);
        long totalCount = total == null ? 0 : total;
        if (totalCount > MAX_EXPORT_ROWS) {
            throw validation("q", "导出条数超过上限（最多 " + MAX_EXPORT_ROWS + " 条），请缩小筛选范围");
        }
        MapSqlParameterSource listParams = new MapSqlParameterSource(query.params())
                .addValue("limit", MAX_EXPORT_ROWS);
        String sql = SELECT_COLUMNS + "WHERE " + query.where()
                + " ORDER BY a.created_at DESC, a.id DESC LIMIT :limit";
        List<AuditLogEntry> rows = jdbc.query(sql, listParams, (rs, rowNum) -> mapEntry(rs));

        StringBuilder csv = new StringBuilder("﻿");
        csv.append("时间(UTC),租户标识,租户标识码,租户名称,操作人邮箱,操作人姓名,动作,资源类型,资源ID,结果,traceId,详情\r\n");
        for (AuditLogEntry entry : rows) {
            csv.append(csvCell(formatTime(entry.getCreatedAt()))).append(',')
                    .append(csvCell(entry.getTenantId())).append(',')
                    .append(csvCell(entry.getTenantCode())).append(',')
                    .append(csvCell(entry.getTenantName())).append(',')
                    .append(csvCell(entry.getActorEmail())).append(',')
                    .append(csvCell(entry.getActorName())).append(',')
                    .append(csvCell(entry.getAction())).append(',')
                    .append(csvCell(entry.getResourceType())).append(',')
                    .append(csvCell(entry.getResourceId())).append(',')
                    .append(csvCell(entry.getResult() == null ? "" : entry.getResult().getValue())).append(',')
                    .append(csvCell(entry.getTraceId())).append(',')
                    .append(csvCell(writeJson(entry.getDetail())))
                    .append("\r\n");
        }
        String timestamp = FILE_TIME.format(OffsetDateTime.now(ZoneOffset.UTC));
        return new ExportFile("audit-logs-" + timestamp + ".csv",
                csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    public record ExportFile(String filename, byte[] content) {
    }

    private QueryParts buildQuery(AuthUser actor, AuditLogSearchRequest request, boolean export) {
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        Long scopeTenant = scopeTenant(actor, request.getTenantId());
        if (request.getFrom() != null && request.getTo() != null && request.getFrom().isAfter(request.getTo())) {
            throw validation("from", "开始时间不能晚于结束时间");
        }
        List<String> clauses = new ArrayList<>();
        Map<String, Object> params = new LinkedHashMap<>();
        if (scopeTenant != null) {
            clauses.add("a.tenant_id = :scopeTenantId");
            params.put("scopeTenantId", scopeTenant);
        }
        String actionPrefix = trimToNull(request.getActionPrefix());
        if (actionPrefix != null) {
            if (actionPrefix.length() > 64) {
                throw validation("actionPrefix", "动作前缀不能超过 64 个字符");
            }
            clauses.add("a.action LIKE :actionPrefixLike ESCAPE '\\'");
            params.put("actionPrefixLike", escapeLike(actionPrefix) + "%");
        }
        String resourceType = trimToNull(request.getResourceType());
        if (resourceType != null) {
            if (resourceType.length() > 64) {
                throw validation("resourceType", "资源类型不能超过 64 个字符");
            }
            clauses.add("a.resource_type = :resourceType");
            params.put("resourceType", resourceType);
        }
        String actorEmail = trimToNull(request.getActor());
        if (actorEmail != null) {
            if (actorEmail.length() > 254 || !actorEmail.contains("@")) {
                throw validation("actor", "操作人邮箱格式无效");
            }
            clauses.add("LOWER(u.email) = :actorEmail");
            params.put("actorEmail", actorEmail.toLowerCase(Locale.ROOT));
        }
        if (request.getFrom() != null) {
            clauses.add("a.created_at >= :fromTime");
            params.put("fromTime", request.getFrom().withOffsetSameInstant(ZoneOffset.UTC));
        }
        if (request.getTo() != null) {
            clauses.add("a.created_at <= :toTime");
            params.put("toTime", request.getTo().withOffsetSameInstant(ZoneOffset.UTC));
        }
        String q = trimToNull(request.getQ());
        if (q != null) {
            if (q.length() > 200) {
                throw validation("q", "关键字不能超过 200 个字符");
            }
            clauses.add("(LOWER(a.action) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(a.resource_type, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(a.resource_id, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(a.trace_id, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(u.email, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(u.display_name, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(t.code, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(COALESCE(t.name, '')) LIKE :qLike ESCAPE '\\' "
                    + "OR LOWER(CAST(a.detail AS VARCHAR)) LIKE :qLike ESCAPE '\\')");
            params.put("qLike", "%" + escapeLike(q.toLowerCase(Locale.ROOT)) + "%");
        }
        String where = clauses.isEmpty() ? "1 = 1" : String.join(" AND ", clauses);
        return new QueryParts(where, params);
    }

    private Long scopeTenant(AuthUser actor, String requestedTenantId) {
        if (actor == null) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效");
        }
        Long requested = decodeTenantId(requestedTenantId);
        if (!actor.platformAdmin()) {
            if (actor.tenantId() == null) {
                throw new ApiException(ErrorCode.FORBIDDEN, "当前会话未绑定租户");
            }
            if (requested != null && !requested.equals(actor.tenantId())) {
                throw new ApiException(ErrorCode.FORBIDDEN, "无权查看其他租户审计日志");
            }
            return actor.tenantId();
        }
        return requested;
    }

    private static Long decodeTenantId(String raw) {
        String value = trimToNull(raw);
        if (value == null) {
            return null;
        }
        try {
            return PublicId.decode(TENANT_ID_PREFIX, value);
        } catch (IllegalArgumentException ex) {
            throw validation("tenantId", "租户标识格式无效");
        }
    }

    private AuditLogEntry mapEntry(ResultSet rs) throws SQLException {
        long tenantValue = rs.getLong("tenant_id");
        Long tenantId = rs.wasNull() ? null : tenantValue;
        long actorValue = rs.getLong("actor_id");
        Long actorId = rs.wasNull() ? null : actorValue;
        long id = rs.getLong("id");
        String resultValue = rs.getString("result");
        AuditLogEntry entry = new AuditLogEntry()
                .id(PublicId.encode(AUDIT_ID_PREFIX, id))
                .tenantId(tenantId == null ? null : PublicId.encode(TENANT_ID_PREFIX, tenantId))
                .tenantCode(rs.getString("tenant_code"))
                .tenantName(rs.getString("tenant_name"))
                .actorId(actorId == null ? null : PublicId.encode(USER_ID_PREFIX, actorId))
                .actorEmail(rs.getString("actor_email"))
                .actorName(rs.getString("actor_name"))
                .action(rs.getString("action"))
                .resourceType(rs.getString("resource_type"))
                .resourceId(rs.getString("resource_id"))
                .result(RESULT_FAILURE.equalsIgnoreCase(resultValue)
                        ? AuditLogEntry.ResultEnum.FAILURE : AuditLogEntry.ResultEnum.SUCCESS)
                .traceId(rs.getString("trace_id"))
                .detail(readDetail(rs.getString("detail")))
                .createdAt(rs.getObject("created_at", OffsetDateTime.class));
        return entry;
    }

    private Map<String, Object> readDetail(String raw) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(raw, new TypeReference<LinkedHashMap<String, Object>>() {
            });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception ex) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("raw", raw);
            return fallback;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private static String csvCell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty()) {
            char first = text.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || first == '\t' || first == '\r') {
                text = "'" + text;
            }
        }
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }

    private static String formatTime(OffsetDateTime value) {
        return value == null ? "" : ISO_UTC.format(value);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static boolean detectPostgres(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase(Locale.ROOT).contains("postgres");
        } catch (SQLException ex) {
            log.warn("Could not detect database product for audit detail binding: {}", ex.getMessage());
            return false;
        }
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }

    private record QueryParts(String where, Map<String, Object> params) {
    }
}
