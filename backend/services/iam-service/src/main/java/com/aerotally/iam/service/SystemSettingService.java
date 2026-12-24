package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.generated.model.SystemSettings;
import com.aerotally.iam.generated.model.UpdateSettingsRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Platform-level system parameters stored in the singleton {@code system_setting} row.
 */
@Service
public class SystemSettingService {

    private static final String USER_ID_PREFIX = "usr";
    private static final int MIN_ALT_RADIUS_NM = 50;
    private static final int MAX_ALT_RADIUS_NM = 500;
    private static final int MAX_ANNOUNCEMENT_LENGTH = 500;
    private static final String SELECT_SQL = "SELECT default_alternate_radius_nm, announcement, demo_banner_enabled, "
            + "updated_by, updated_at FROM system_setting WHERE id = 1";

    private final NamedParameterJdbcTemplate jdbc;
    private final AuditLogService auditLogService;
    private final TransactionTemplate transactionTemplate;

    public SystemSettingService(NamedParameterJdbcTemplate jdbc,
                                AuditLogService auditLogService,
                                TransactionTemplate transactionTemplate) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
        this.transactionTemplate = transactionTemplate;
    }

    public SystemSettings get() {
        SettingRow row = readRow();
        if (row == null) {
            SystemSettings defaults = new SystemSettings();
            defaults.setDefaultAlternateRadiusNm(200);
            defaults.setAnnouncement("");
            defaults.setDemoBannerEnabled(true);
            defaults.setUpdatedBy(null);
            defaults.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            return defaults;
        }
        return toModel(row);
    }

    public SystemSettings update(AuthUser actor, UpdateSettingsRequest request) {
        if (actor == null) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效");
        }
        ValidatedSettings validated = validate(request);
        return transactionTemplate.execute(status -> {
            SettingRow before = readRow();
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("radius", validated.radius())
                    .addValue("announcement", validated.announcement())
                    .addValue("enabled", validated.demoBannerEnabled())
                    .addValue("updatedBy", actor.userId())
                    .addValue("updatedAt", now);
            int updated = jdbc.update("UPDATE system_setting SET default_alternate_radius_nm = :radius, "
                    + "announcement = :announcement, demo_banner_enabled = :enabled, updated_by = :updatedBy, "
                    + "updated_at = :updatedAt WHERE id = 1", params);
            if (updated == 0) {
                jdbc.update("INSERT INTO system_setting (id, default_alternate_radius_nm, announcement, "
                        + "demo_banner_enabled, updated_by, updated_at) VALUES (1, :radius, :announcement, "
                        + ":enabled, :updatedBy, :updatedAt)", params);
            }
            SystemSettings result = new SystemSettings();
            result.setDefaultAlternateRadiusNm(validated.radius());
            result.setAnnouncement(validated.announcement());
            result.setDemoBannerEnabled(validated.demoBannerEnabled());
            result.setUpdatedBy(PublicId.encode(USER_ID_PREFIX, actor.userId()));
            result.setUpdatedAt(now);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("defaultAlternateRadiusNm", validated.radius());
            detail.put("demoBannerEnabled", validated.demoBannerEnabled());
            detail.put("announcementChanged", before == null
                    || !Objects.equals(before.announcement(), validated.announcement()));
            auditLogService.record(null, actor.userId(), "settings.updated", "system_setting", "system",
                    AuditLogService.RESULT_SUCCESS, detail);
            return result;
        });
    }

    private SettingRow readRow() {
        List<SettingRow> rows = jdbc.query(SELECT_SQL, (rs, rowNum) -> {
            long updatedBy = rs.getLong("updated_by");
            Long updatedByValue = rs.wasNull() ? null : updatedBy;
            OffsetDateTime updatedAt = rs.getObject("updated_at", OffsetDateTime.class);
            return new SettingRow(
                    rs.getInt("default_alternate_radius_nm"),
                    rs.getString("announcement"),
                    rs.getBoolean("demo_banner_enabled"),
                    updatedByValue,
                    updatedAt);
        });
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static SystemSettings toModel(SettingRow row) {
        SystemSettings model = new SystemSettings();
        model.setDefaultAlternateRadiusNm(row.radius());
        model.setAnnouncement(row.announcement() == null ? "" : row.announcement());
        model.setDemoBannerEnabled(row.demoBannerEnabled());
        model.setUpdatedBy(row.updatedBy() == null ? null : PublicId.encode(USER_ID_PREFIX, row.updatedBy()));
        model.setUpdatedAt(row.updatedAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : row.updatedAt());
        return model;
    }

    private static ValidatedSettings validate(UpdateSettingsRequest request) {
        List<FieldIssue> issues = new ArrayList<>();
        if (request == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue("request", "请求体不能为空")));
        }
        Integer radius = request.getDefaultAlternateRadiusNm();
        if (radius == null || radius < MIN_ALT_RADIUS_NM || radius > MAX_ALT_RADIUS_NM) {
            issues.add(new FieldIssue("defaultAlternateRadiusNm", "默认备降半径必须在 50..500 NM 之间"));
        }
        String announcement = request.getAnnouncement();
        if (announcement == null) {
            issues.add(new FieldIssue("announcement", "公告文案不能为空"));
        } else {
            announcement = announcement.trim();
            if (announcement.length() > MAX_ANNOUNCEMENT_LENGTH) {
                issues.add(new FieldIssue("announcement", "公告文案不能超过 500 个字符"));
            }
        }
        Boolean demoBannerEnabled = request.getDemoBannerEnabled();
        if (demoBannerEnabled == null) {
            issues.add(new FieldIssue("demoBannerEnabled", "演示横幅开关不能为空"));
        }
        if (!issues.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败", issues);
        }
        return new ValidatedSettings(radius, announcement, demoBannerEnabled);
    }

    private record SettingRow(int radius, String announcement, boolean demoBannerEnabled,
                              Long updatedBy, OffsetDateTime updatedAt) {
    }

    private record ValidatedSettings(int radius, String announcement, boolean demoBannerEnabled) {
    }
}
