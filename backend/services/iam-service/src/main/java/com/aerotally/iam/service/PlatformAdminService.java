package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.PlanRow;
import com.aerotally.iam.domain.mapper.PlatformUserMapper;
import com.aerotally.iam.domain.mapper.PlatformUserRow;
import com.aerotally.iam.domain.mapper.RefreshTokenMapper;
import com.aerotally.iam.domain.mapper.SubscriptionPlanMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.generated.model.CreatePlatformUserRequest;
import com.aerotally.iam.generated.model.CreatePlatformUserResponse;
import com.aerotally.iam.generated.model.CreateSubscriptionPlanRequest;
import com.aerotally.iam.generated.model.PlatformUser;
import com.aerotally.iam.generated.model.PlatformUserPage;
import com.aerotally.iam.generated.model.ResetPlatformUserPasswordResponse;
import com.aerotally.iam.generated.model.SubscriptionPlan;
import com.aerotally.iam.generated.model.UpdatePlatformUserRequest;
import com.aerotally.iam.generated.model.UpdateSubscriptionPlanRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Platform admin account management and subscription plan catalog editing.
 */
@Service
public class PlatformAdminService {

    public static final String PLAN_ID_PREFIX = "pl";
    private static final String USER_ID_PREFIX = "usr";
    private static final String ROLE_PLATFORM_ADMIN = "PLATFORM_ADMIN";
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_DISABLED = "DISABLED";
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private static final int MAX_PAGE = 10_000;
    private static final Pattern PLAN_CODE = Pattern.compile("^[a-z0-9-]{1,32}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final PlatformUserMapper platformUserMapper;
    private final SubscriptionPlanMapper planMapper;
    private final UserAccountMapper userAccountMapper;
    private final RefreshTokenMapper refreshTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final NamedParameterJdbcTemplate jdbc;
    private final boolean postgres;

    public PlatformAdminService(PlatformUserMapper platformUserMapper,
                                SubscriptionPlanMapper planMapper,
                                UserAccountMapper userAccountMapper,
                                RefreshTokenMapper refreshTokenMapper,
                                PasswordEncoder passwordEncoder,
                                TransactionTemplate transactionTemplate,
                                AuditLogService auditLogService,
                                ObjectMapper objectMapper,
                                NamedParameterJdbcTemplate jdbc,
                                DataSource dataSource) {
        this.platformUserMapper = platformUserMapper;
        this.planMapper = planMapper;
        this.userAccountMapper = userAccountMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = transactionTemplate;
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.postgres = detectPostgres(dataSource);
    }

    public PlatformUserPage listPlatformUsers(AuthUser actor, String rawQ, String rawStatus,
                                              Integer page, Integer size) {
        AdminTenantService.requirePlatformAdmin(actor);
        int pageNo = validatePage(page);
        int pageSize = validateSize(size);
        String q = normalizeLike(rawQ);
        String status = normalizeUserStatusFilter(rawStatus);
        long total = platformUserMapper.countPlatformUsers(q, status);
        long offset = (long) (pageNo - 1) * pageSize;
        List<PlatformUser> items = offset >= total
                ? List.of()
                : platformUserMapper.findPlatformUsers(q, status, pageSize, offset).stream()
                .map(PlatformAdminService::toPlatformUser)
                .toList();
        return new PlatformUserPage()
                .items(items)
                .page(pageNo)
                .size(pageSize)
                .total((int) Math.min(Integer.MAX_VALUE, total));
    }

    public CreatePlatformUserResponse createPlatformUser(AuthUser actor, CreatePlatformUserRequest request) {
        AdminTenantService.requirePlatformAdmin(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String email = request.getEmail() == null
                ? "" : request.getEmail().trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw validation("email", "邮箱格式无效");
        }
        String displayName = request.getDisplayName() == null ? "" : request.getDisplayName().trim();
        if (displayName.isEmpty() || displayName.length() > 100) {
            throw validation("displayName", "姓名必填且不超过 100 个字符");
        }
        if (userAccountMapper.selectCount(new LambdaQueryWrapper<UserAccount>()
                .eq(UserAccount::getEmail, email)) > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "该邮箱已被使用",
                    List.of(new FieldIssue("email", "该邮箱已被使用")));
        }
        String initialPassword = PasswordGenerator.generate();
        String passwordHash = passwordEncoder.encode(initialPassword);
        try {
            UserAccount user = transactionTemplate.execute(status -> {
                UserAccount account = new UserAccount();
                account.setEmail(email);
                account.setPasswordHash(passwordHash);
                account.setDisplayName(displayName);
                account.setStatus(STATUS_ACTIVE);
                account.setPlatformAdmin(true);
                account.setTokenVersion(1);
                userAccountMapper.insert(account);
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("email", email);
                detail.put("displayName", displayName);
                auditLogService.record(null, actor.userId(), "platform_user.created", "user",
                        PublicId.encode(USER_ID_PREFIX, account.getId()),
                        AuditLogService.RESULT_SUCCESS, detail);
                return account;
            });
            if (user == null) {
                throw new ApiException(ErrorCode.INTERNAL_ERROR, "创建平台用户失败");
            }
            UserAccount persisted = userAccountMapper.selectById(user.getId());
            PlatformUser model = toPlatformUser(persisted == null ? user : persisted);
            return new CreatePlatformUserResponse().user(model).initialPassword(initialPassword);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "该邮箱已被使用",
                    List.of(new FieldIssue("email", "该邮箱已被使用")));
        }
    }

    public PlatformUser updatePlatformUser(AuthUser actor, String rawId, UpdatePlatformUserRequest request) {
        AdminTenantService.requirePlatformAdmin(actor);
        if (request == null || (request.getDisplayName() == null && request.getStatus() == null)) {
            throw validation("request", "至少提供 displayName 或 status 之一");
        }
        long userId = decodeUserId(rawId);
        UserAccount existing = userAccountMapper.selectById(userId);
        if (existing == null || !Boolean.TRUE.equals(existing.getPlatformAdmin())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "平台用户不存在");
        }
        String newDisplayName = existing.getDisplayName();
        if (request.getDisplayName() != null) {
            String trimmed = request.getDisplayName().trim();
            if (trimmed.isEmpty() || trimmed.length() > 100) {
                throw validation("displayName", "姓名必填且不超过 100 个字符");
            }
            newDisplayName = trimmed;
        }
        String newStatus = existing.getStatus();
        if (request.getStatus() != null) {
            newStatus = request.getStatus().getValue();
            if (!STATUS_ACTIVE.equals(newStatus) && !STATUS_DISABLED.equals(newStatus)) {
                throw validation("status", "status 仅支持 ACTIVE 或 DISABLED");
            }
        }
        if (userId == actor.userId() && STATUS_DISABLED.equals(newStatus)) {
            throw new ApiException(ErrorCode.CONFLICT, "不能禁用当前登录账号");
        }
        boolean statusChanged = !newStatus.equals(existing.getStatus());
        boolean nameChanged = !newDisplayName.equals(existing.getDisplayName());
        if (!statusChanged && !nameChanged) {
            return toPlatformUser(existing);
        }
        String finalDisplayName = newDisplayName;
        String finalStatus = newStatus;
        transactionTemplate.executeWithoutResult(status -> {
            UserAccount update = new UserAccount();
            update.setId(userId);
            update.setDisplayName(finalDisplayName);
            update.setStatus(finalStatus);
            update.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC).withNano(0));
            userAccountMapper.updateById(update);
            if (statusChanged && STATUS_DISABLED.equals(finalStatus)) {
                userAccountMapper.incrementTokenVersion(userId);
                refreshTokenMapper.revokeByUser(userId, OffsetDateTime.now(ZoneOffset.UTC));
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("oldDisplayName", existing.getDisplayName());
            detail.put("newDisplayName", finalDisplayName);
            detail.put("oldStatus", existing.getStatus());
            detail.put("newStatus", finalStatus);
            auditLogService.record(null, actor.userId(), "platform_user.updated", "user",
                    PublicId.encode(USER_ID_PREFIX, userId), AuditLogService.RESULT_SUCCESS, detail);
        });
        UserAccount updated = userAccountMapper.selectById(userId);
        return toPlatformUser(updated == null ? existing : updated);
    }

    public ResetPlatformUserPasswordResponse resetPlatformUserPassword(AuthUser actor, String rawId) {
        AdminTenantService.requirePlatformAdmin(actor);
        long userId = decodeUserId(rawId);
        UserAccount existing = userAccountMapper.selectById(userId);
        if (existing == null || !Boolean.TRUE.equals(existing.getPlatformAdmin())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "平台用户不存在");
        }
        String newPassword = PasswordGenerator.generate();
        String passwordHash = passwordEncoder.encode(newPassword);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
        transactionTemplate.executeWithoutResult(status -> {
            UserAccount update = new UserAccount();
            update.setId(userId);
            update.setPasswordHash(passwordHash);
            update.setUpdatedAt(now);
            userAccountMapper.updateById(update);
            userAccountMapper.incrementTokenVersion(userId);
            refreshTokenMapper.revokeByUser(userId, now);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("email", existing.getEmail());
            detail.put("self", userId == actor.userId());
            detail.put("sessionsRevoked", true);
            auditLogService.record(null, actor.userId(), "platform_user.password_reset", "user",
                    PublicId.encode(USER_ID_PREFIX, userId), AuditLogService.RESULT_SUCCESS, detail);
        });
        UserAccount updated = userAccountMapper.selectById(userId);
        return new ResetPlatformUserPasswordResponse()
                .user(toPlatformUser(updated == null ? existing : updated))
                .initialPassword(newPassword);
    }

    public SubscriptionPlan createPlan(AuthUser actor, CreateSubscriptionPlanRequest request) {
        AdminTenantService.requirePlatformAdmin(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String code = request.getCode() == null ? "" : request.getCode().trim().toLowerCase(Locale.ROOT);
        if (!PLAN_CODE.matcher(code).matches()) {
            throw validation("code", "套餐代码须为 1–32 位小写字母、数字或连字符");
        }
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty() || name.length() > 128) {
            throw validation("name", "套餐名称必填且不超过 128 个字符");
        }
        String description = normalizeDescription(request.getDescription());
        Integer priceCents = request.getPriceCents();
        if (priceCents == null || priceCents < 0) {
            throw validation("priceCents", "priceCents 不能为负数");
        }
        Integer calcQuota = request.getCalcQuotaMonthly();
        if (calcQuota == null || calcQuota < 1) {
            throw validation("calcQuotaMonthly", "calcQuotaMonthly 必须大于等于 1");
        }
        if (request.getStatus() == null) {
            throw validation("status", "status 为必填");
        }
        String status = request.getStatus().getValue();
        if (planMapper.findPlanByCode(code) != null) {
            throw new ApiException(ErrorCode.CONFLICT, "套餐代码已存在",
                    List.of(new FieldIssue("code", "套餐代码已存在")));
        }
        Map<String, Boolean> features = request.getFeatures() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(request.getFeatures());
        String featureExpr = postgres ? "CAST(:features AS jsonb)" : ":features";
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                MapSqlParameterSource params = new MapSqlParameterSource()
                        .addValue("code", code)
                        .addValue("name", name)
                        .addValue("description", description)
                        .addValue("features", writeFeatures(features))
                        .addValue("quota", calcQuota)
                        .addValue("price", priceCents)
                        .addValue("status", status);
                jdbc.update("INSERT INTO subscription_plan "
                        + "(code, name, description, features, calc_quota, price_cents, status) "
                        + "VALUES (:code, :name, :description, " + featureExpr
                        + ", :quota, :price, :status)", params);
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("code", code);
                detail.put("name", name);
                detail.put("priceCents", priceCents);
                detail.put("calcQuotaMonthly", calcQuota);
                detail.put("status", status);
                auditLogService.record(null, actor.userId(), "subscription_plan.created", "subscription_plan",
                        code, AuditLogService.RESULT_SUCCESS, detail);
            });
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "套餐代码已存在",
                    List.of(new FieldIssue("code", "套餐代码已存在")));
        }
        PlanRow row = planMapper.findPlanByCode(code);
        if (row == null) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "创建套餐失败");
        }
        return toPlan(row, objectMapper, postgres);
    }

    public SubscriptionPlan updatePlan(AuthUser actor, String rawId, UpdateSubscriptionPlanRequest request) {
        AdminTenantService.requirePlatformAdmin(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        long planId;
        try {
            planId = PublicId.decode(PLAN_ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw validation("id", "套餐标识格式无效");
        }
        PlanRow existing = planMapper.findPlanById(planId);
        if (existing == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "套餐不存在");
        }
        String name = existing.getName();
        if (request.getName() != null) {
            String trimmed = request.getName().trim();
            if (trimmed.isEmpty() || trimmed.length() > 128) {
                throw validation("name", "套餐名称必填且不超过 128 个字符");
            }
            name = trimmed;
        }
        String description = existing.getDescription();
        if (request.getDescription() != null) {
            description = normalizeDescription(request.getDescription());
        }
        Integer priceCents = existing.getPriceCents();
        if (request.getPriceCents() != null) {
            if (request.getPriceCents() < 0) {
                throw validation("priceCents", "priceCents 不能为负数");
            }
            priceCents = request.getPriceCents();
        }
        Integer calcQuota = existing.getCalcQuota();
        if (request.getCalcQuotaMonthly() != null) {
            if (request.getCalcQuotaMonthly() < 1) {
                throw validation("calcQuotaMonthly", "calcQuotaMonthly 必须大于等于 1");
            }
            calcQuota = request.getCalcQuotaMonthly();
        }
        String status = existing.getStatus();
        if (request.getStatus() != null) {
            status = request.getStatus().getValue();
        }
        Map<String, Boolean> features = request.getFeatures() == null
                ? parseFeatures(existing.getFeatures()) : new LinkedHashMap<>(request.getFeatures());
        String featureExpr = postgres ? "CAST(:features AS jsonb)" : ":features";
        String finalName = name;
        String finalDescription = description;
        Integer finalPrice = priceCents;
        Integer finalQuota = calcQuota;
        String finalStatus = status;
        transactionTemplate.executeWithoutResult(tx -> {
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("id", planId)
                    .addValue("name", finalName)
                    .addValue("description", finalDescription)
                    .addValue("features", writeFeatures(features))
                    .addValue("quota", finalQuota)
                    .addValue("price", finalPrice)
                    .addValue("status", finalStatus);
            jdbc.update("UPDATE subscription_plan SET name = :name, description = :description, "
                    + "features = " + featureExpr + ", calc_quota = :quota, price_cents = :price, "
                    + "status = :status WHERE id = :id", params);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("code", existing.getCode());
            detail.put("name", finalName);
            detail.put("priceCents", finalPrice);
            detail.put("calcQuotaMonthly", finalQuota);
            detail.put("status", finalStatus);
            auditLogService.record(null, actor.userId(), "subscription_plan.updated", "subscription_plan",
                    existing.getCode(), AuditLogService.RESULT_SUCCESS, detail);
        });
        PlanRow updated = planMapper.findPlanById(planId);
        return toPlan(updated == null ? existing : updated, objectMapper, postgres);
    }

    public static SubscriptionPlan toPlan(PlanRow row, ObjectMapper objectMapper, boolean postgres) {
        SubscriptionPlan plan = new SubscriptionPlan()
                .id(PublicId.encode(PLAN_ID_PREFIX, row.getId()))
                .code(row.getCode())
                .name(row.getName())
                .priceCents(row.getPriceCents() == null ? 0 : row.getPriceCents())
                .calcQuotaMonthly(row.getCalcQuota() == null ? 0 : row.getCalcQuota())
                .features(parseFeatures(row.getFeatures(), objectMapper))
                .status("ACTIVE".equals(row.getStatus())
                        ? SubscriptionPlan.StatusEnum.ACTIVE : SubscriptionPlan.StatusEnum.INACTIVE);
        if (row.getDescription() != null) {
            plan.description(row.getDescription());
        }
        return plan;
    }

    private static Map<String, Boolean> parseFeatures(String raw, ObjectMapper objectMapper) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Boolean> parsed = objectMapper.readValue(raw,
                    new TypeReference<LinkedHashMap<String, Boolean>>() {
                    });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception ex) {
            return new LinkedHashMap<>();
        }
    }

    private Map<String, Boolean> parseFeatures(String raw) {
        return parseFeatures(raw, objectMapper);
    }

    private String writeFeatures(Map<String, Boolean> features) {
        try {
            return objectMapper.writeValueAsString(features);
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "features 格式无效");
        }
    }

    private static String normalizeDescription(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 500) {
            throw validation("description", "description 不得超过 500 个字符");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static PlatformUser toPlatformUser(PlatformUserRow row) {
        return new PlatformUser()
                .id(PublicId.encode(USER_ID_PREFIX, row.getId()))
                .email(row.getEmail())
                .displayName(row.getDisplayName())
                .roles(List.of(ROLE_PLATFORM_ADMIN))
                .status(STATUS_DISABLED.equals(row.getStatus())
                        ? PlatformUser.StatusEnum.DISABLED : PlatformUser.StatusEnum.ACTIVE)
                .createdAt(row.getCreatedAt());
    }

    private static PlatformUser toPlatformUser(UserAccount user) {
        return new PlatformUser()
                .id(PublicId.encode(USER_ID_PREFIX, user.getId()))
                .email(user.getEmail())
                .displayName(user.getDisplayName())
                .roles(List.of(ROLE_PLATFORM_ADMIN))
                .status(STATUS_DISABLED.equals(user.getStatus())
                        ? PlatformUser.StatusEnum.DISABLED : PlatformUser.StatusEnum.ACTIVE)
                .createdAt(user.getCreatedAt());
    }

    private static long decodeUserId(String rawId) {
        try {
            return PublicId.decode(USER_ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw validation("id", "用户标识格式无效");
        }
    }

    private static String normalizeLike(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeUserStatusFilter(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank() || "ALL".equalsIgnoreCase(rawStatus.trim())) {
            return null;
        }
        String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalized) && !"DISABLED".equals(normalized)) {
            throw validation("status", "status 仅支持 ALL、ACTIVE 或 DISABLED");
        }
        return normalized;
    }

    private static int validatePage(Integer page) {
        int value = page == null ? 1 : page;
        if (value < 1 || value > MAX_PAGE) {
            throw validation("page", "page 必须在 1.." + MAX_PAGE + " 之间");
        }
        return value;
    }

    private static int validateSize(Integer size) {
        int value = size == null ? DEFAULT_SIZE : size;
        if (value < 1 || value > MAX_SIZE) {
            throw validation("size", "size 必须在 1.." + MAX_SIZE + " 之间");
        }
        return value;
    }

    private static boolean detectPostgres(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase(Locale.ROOT).contains("postgres");
        } catch (SQLException ex) {
            return false;
        }
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
