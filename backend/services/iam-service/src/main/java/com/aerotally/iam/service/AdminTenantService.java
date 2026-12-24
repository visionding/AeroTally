package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.TenantMember;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.AdminTenantMapper;
import com.aerotally.iam.domain.mapper.AdminTenantRow;
import com.aerotally.iam.domain.mapper.PlanRow;
import com.aerotally.iam.domain.mapper.RefreshTokenMapper;
import com.aerotally.iam.domain.mapper.SubscriptionMapper;
import com.aerotally.iam.domain.mapper.SubscriptionPlanMapper;
import com.aerotally.iam.domain.mapper.SubscriptionRecordRow;
import com.aerotally.iam.domain.mapper.SubscriptionRow;
import com.aerotally.iam.domain.mapper.TeamMemberView;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.domain.mapper.RoleMapper;
import com.aerotally.iam.generated.model.AdminTenant;
import com.aerotally.iam.generated.model.CreateTenantRequest;
import com.aerotally.iam.generated.model.CreateTenantResponse;
import com.aerotally.iam.generated.model.Subscription;
import com.aerotally.iam.generated.model.SubscriptionRecord;
import com.aerotally.iam.generated.model.SubscriptionRecordPage;
import com.aerotally.iam.generated.model.TeamMember;
import com.aerotally.iam.generated.model.TenantPage;
import com.aerotally.iam.generated.model.UpdateTenantRequest;
import com.aerotally.iam.generated.model.UpdateTenantSubscriptionRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Platform admin tenant management: list/create/update tenants, adjust subscriptions and inspect members.
 */
@Service
public class AdminTenantService {

    private static final String TENANT_ID_PREFIX = "tn";
    private static final String USER_ID_PREFIX = "usr";
    private static final String MEMBERSHIP_ID_PREFIX = "tm";
    private static final String ROLE_TENANT_ADMIN = "TENANT_ADMIN";
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_SUSPENDED = "SUSPENDED";
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private static final int MAX_PAGE = 10_000;
    private static final Pattern TENANT_CODE = Pattern.compile("^[a-z0-9-]{3,32}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final AdminTenantMapper tenantMapper;
    private final SubscriptionPlanMapper planMapper;
    private final SubscriptionMapper subscriptionMapper;
    private final UserAccountMapper userAccountMapper;
    private final TenantMemberMapper tenantMemberMapper;
    private final RoleMapper roleMapper;
    private final RefreshTokenMapper refreshTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public AdminTenantService(AdminTenantMapper tenantMapper,
                              SubscriptionPlanMapper planMapper,
                              SubscriptionMapper subscriptionMapper,
                              UserAccountMapper userAccountMapper,
                              TenantMemberMapper tenantMemberMapper,
                              RoleMapper roleMapper,
                              RefreshTokenMapper refreshTokenMapper,
                              PasswordEncoder passwordEncoder,
                              TransactionTemplate transactionTemplate,
                              AuditLogService auditLogService,
                              ObjectMapper objectMapper) {
        this.tenantMapper = tenantMapper;
        this.planMapper = planMapper;
        this.subscriptionMapper = subscriptionMapper;
        this.userAccountMapper = userAccountMapper;
        this.tenantMemberMapper = tenantMemberMapper;
        this.roleMapper = roleMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = transactionTemplate;
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
    }

    public TenantPage listTenants(AuthUser actor, String rawQ, String rawStatus, String rawPlanCode,
                                  Integer page, Integer size) {
        requirePlatformAdmin(actor);
        int pageNo = validatePage(page);
        int pageSize = validateSize(size);
        String q = normalizeLike(rawQ);
        String status = normalizeTenantStatusFilter(rawStatus);
        String planCode = normalizePlanCode(rawPlanCode);
        long total = tenantMapper.countTenants(q, status, planCode);
        long offset = (long) (pageNo - 1) * pageSize;
        List<AdminTenant> items = offset >= total
                ? List.of()
                : tenantMapper.findTenants(q, status, planCode, pageSize, offset).stream()
                .map(AdminTenantService::toTenant)
                .toList();
        return new TenantPage()
                .items(items)
                .page(pageNo)
                .size(pageSize)
                .total((int) Math.min(Integer.MAX_VALUE, total));
    }

    public AdminTenant getTenant(AuthUser actor, String rawId) {
        requirePlatformAdmin(actor);
        return toTenant(requireTenant(rawId));
    }

    public CreateTenantResponse createTenant(AuthUser actor, CreateTenantRequest request) {
        requirePlatformAdmin(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String code = request.getCode() == null ? "" : request.getCode().trim().toLowerCase(Locale.ROOT);
        if (!TENANT_CODE.matcher(code).matches()) {
            throw validation("code", "租户代码须为 3–32 位小写字母、数字或连字符");
        }
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty() || name.length() > 128) {
            throw validation("name", "租户名称必填且不超过 128 个字符");
        }
        String adminEmail = request.getAdminEmail() == null
                ? "" : request.getAdminEmail().trim().toLowerCase(Locale.ROOT);
        if (adminEmail.length() > 254 || !EMAIL.matcher(adminEmail).matches()) {
            throw validation("adminEmail", "管理员邮箱格式无效");
        }
        String adminDisplayName = request.getAdminDisplayName() == null
                ? "" : request.getAdminDisplayName().trim();
        if (adminDisplayName.isEmpty() || adminDisplayName.length() > 100) {
            throw validation("adminDisplayName", "管理员姓名必填且不超过 100 个字符");
        }
        String planCode = request.getPlanCode() == null
                ? "" : request.getPlanCode().trim().toLowerCase(Locale.ROOT);
        PlanRow plan = planCode.isEmpty() ? null : planMapper.findPlanByCode(planCode);
        if (plan == null || !STATUS_ACTIVE.equals(plan.getStatus())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "套餐不存在或已停用");
        }
        if (tenantMapper.countTenantByCode(code) > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "租户代码已存在",
                    List.of(new FieldIssue("code", "租户代码已存在")));
        }
        Long existingUser = userAccountMapper.selectCount(new LambdaQueryWrapper<UserAccount>()
                .eq(UserAccount::getEmail, adminEmail));
        if (existingUser != null && existingUser > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "管理员邮箱已被使用",
                    List.of(new FieldIssue("adminEmail", "管理员邮箱已被使用")));
        }
        Long roleId = roleMapper.findTenantRoleIdByCode(ROLE_TENANT_ADMIN);
        if (roleId == null) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "租户管理员角色未初始化");
        }
        String initialPassword = PasswordGenerator.generate();
        String passwordHash = passwordEncoder.encode(initialPassword);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
        AdminTenantRow created;
        try {
            created = transactionTemplate.execute(status -> {
                AdminTenantRow tenant = new AdminTenantRow();
                tenant.setCode(code);
                tenant.setName(name);
                tenant.setStatus(STATUS_ACTIVE);
                tenantMapper.insertTenant(tenant);
                long tenantId = tenant.getId();
                tenantMapper.insertTenantSubscription(tenantId, plan.getId(), now, null, null);

                UserAccount user = new UserAccount();
                user.setEmail(adminEmail);
                user.setPasswordHash(passwordHash);
                user.setDisplayName(adminDisplayName);
                user.setStatus(STATUS_ACTIVE);
                user.setPlatformAdmin(false);
                user.setTokenVersion(1);
                userAccountMapper.insert(user);

                TenantMember member = new TenantMember();
                member.setTenantId(tenantId);
                member.setUserId(user.getId());
                member.setRoleId(roleId);
                member.setStatus(STATUS_ACTIVE);
                tenantMemberMapper.insert(member);

                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("code", code);
                detail.put("name", name);
                detail.put("planCode", planCode);
                detail.put("adminEmail", adminEmail);
                auditLogService.record(tenantId, actor.userId(), "tenant.created", "tenant",
                        PublicId.encode(TENANT_ID_PREFIX, tenantId), AuditLogService.RESULT_SUCCESS, detail);
                return tenantMapper.findTenantById(tenantId);
            });
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "租户代码或管理员邮箱已存在");
        }
        if (created == null) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "创建租户失败");
        }
        return new CreateTenantResponse()
                .tenant(toTenant(created))
                .initialPassword(initialPassword);
    }

    public AdminTenant updateTenant(AuthUser actor, String rawId, UpdateTenantRequest request) {
        requirePlatformAdmin(actor);
        if (request == null || (request.getName() == null && request.getStatus() == null)) {
            throw validation("request", "至少提供 name 或 status 之一");
        }
        long tenantId = decodeTenantId(rawId);
        AdminTenantRow existing = requireTenantById(tenantId);
        String newName = existing.getName();
        if (request.getName() != null) {
            String trimmed = request.getName().trim();
            if (trimmed.isEmpty() || trimmed.length() > 128) {
                throw validation("name", "租户名称必填且不超过 128 个字符");
            }
            newName = trimmed;
        }
        String newStatus = existing.getStatus();
        if (request.getStatus() != null) {
            newStatus = request.getStatus().getValue();
            if (!STATUS_ACTIVE.equals(newStatus) && !STATUS_SUSPENDED.equals(newStatus)) {
                throw validation("status", "status 仅支持 ACTIVE 或 SUSPENDED");
            }
        }
        boolean statusChanged = !newStatus.equals(existing.getStatus());
        boolean nameChanged = !newName.equals(existing.getName());
        if (!statusChanged && !nameChanged) {
            return toTenant(existing);
        }
        String finalName = newName;
        String finalStatus = newStatus;
        transactionTemplate.executeWithoutResult(status -> {
            tenantMapper.updateTenant(tenantId, finalName, finalStatus);
            if (statusChanged && STATUS_SUSPENDED.equals(finalStatus)) {
                refreshTokenMapper.revokeByTenant(tenantId, OffsetDateTime.now(ZoneOffset.UTC));
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("oldName", existing.getName());
            detail.put("newName", finalName);
            detail.put("oldStatus", existing.getStatus());
            detail.put("newStatus", finalStatus);
            auditLogService.record(tenantId, actor.userId(), "tenant.updated", "tenant",
                    PublicId.encode(TENANT_ID_PREFIX, tenantId), AuditLogService.RESULT_SUCCESS, detail);
        });
        return toTenant(requireTenantById(tenantId));
    }

    public Subscription updateTenantSubscription(AuthUser actor, String rawId,
                                                 UpdateTenantSubscriptionRequest request) {
        requirePlatformAdmin(actor);
        if (request == null || request.getPlanCode() == null || request.getPlanCode().isBlank()) {
            throw validation("planCode", "planCode 为必填");
        }
        long tenantId = decodeTenantId(rawId);
        AdminTenantRow existing = requireTenantById(tenantId);
        String planCode = request.getPlanCode().trim().toLowerCase(Locale.ROOT);
        PlanRow plan = planMapper.findPlanByCode(planCode);
        if (plan == null || !STATUS_ACTIVE.equals(plan.getStatus())) {
            throw new ApiException(ErrorCode.NOT_FOUND, "套餐不存在或已停用");
        }
        Integer quotaOverride = request.getQuotaOverride();
        if (quotaOverride != null && quotaOverride < 0) {
            throw validation("quotaOverride", "quotaOverride 不能为负数");
        }
        OffsetDateTime endsAt = request.getEndsAt() != null ? request.getEndsAt() : existing.getEndsAt();
        transactionTemplate.executeWithoutResult(status -> {
            if (tenantMapper.countTenantSubscription(tenantId) == 0) {
                tenantMapper.insertTenantSubscription(tenantId, plan.getId(),
                        OffsetDateTime.now(ZoneOffset.UTC).withNano(0), endsAt, quotaOverride);
            } else {
                tenantMapper.updateTenantSubscription(tenantId, plan.getId(), quotaOverride, endsAt);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("oldPlanCode", existing.getPlanCode());
            detail.put("newPlanCode", planCode);
            detail.put("quotaOverride", quotaOverride);
            detail.put("endsAt", endsAt == null ? null : endsAt.toString());
            auditLogService.record(tenantId, actor.userId(), "tenant.subscription.updated", "tenant",
                    PublicId.encode(TENANT_ID_PREFIX, tenantId), AuditLogService.RESULT_SUCCESS, detail);
        });
        SubscriptionRow row = subscriptionMapper.findSubscription(tenantId);
        if (row == null) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "订阅更新失败");
        }
        return toSubscription(row);
    }

    public List<TeamMember> listTenantMembers(AuthUser actor, String rawId) {
        requirePlatformAdmin(actor);
        long tenantId = decodeTenantId(rawId);
        requireTenantById(tenantId);
        return tenantMemberMapper.findMembersByTenant(tenantId).stream()
                .map(AdminTenantService::toMember)
                .toList();
    }

    public SubscriptionRecordPage listSubscriptions(AuthUser actor, String rawTenantId, String rawStatus,
                                                    Integer page, Integer size) {
        requirePlatformAdmin(actor);
        int pageNo = validatePage(page);
        int pageSize = validateSize(size);
        Long tenantId = null;
        if (rawTenantId != null && !rawTenantId.isBlank()) {
            try {
                tenantId = PublicId.decode(TENANT_ID_PREFIX, rawTenantId.trim());
            } catch (IllegalArgumentException ex) {
                throw validation("tenantId", "租户标识格式无效");
            }
        }
        String status = null;
        if (rawStatus != null && !rawStatus.isBlank()) {
            String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
            if (!"ACTIVE".equals(normalized) && !"EXPIRED".equals(normalized)) {
                throw validation("status", "status 仅支持 ACTIVE 或 EXPIRED");
            }
            status = normalized;
        }
        long total = subscriptionMapper.countAllSubscriptions(tenantId, status);
        long offset = (long) (pageNo - 1) * pageSize;
        List<SubscriptionRecord> items = offset >= total
                ? List.of()
                : subscriptionMapper.findAllSubscriptions(tenantId, status, pageSize, offset).stream()
                .map(AdminTenantService::toSubscriptionRecord)
                .toList();
        return new SubscriptionRecordPage()
                .items(items)
                .page(pageNo)
                .size(pageSize)
                .total((int) Math.min(Integer.MAX_VALUE, total));
    }

    private AdminTenantRow requireTenant(String rawId) {
        return requireTenantById(decodeTenantId(rawId));
    }

    private AdminTenantRow requireTenantById(long tenantId) {
        AdminTenantRow row = tenantMapper.findTenantById(tenantId);
        if (row == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "租户不存在");
        }
        return row;
    }

    private Subscription toSubscription(SubscriptionRow row) {
        int quota = row.getCalcQuota() == null ? 0 : row.getCalcQuota();
        int used = row.getUsedCalcCount() == null ? 0 : row.getUsedCalcCount();
        Subscription subscription = new Subscription()
                .planCode(row.getPlanCode())
                .planName(row.getPlanName())
                .status(row.getStatus())
                .startsAt(row.getStartsAt())
                .calcQuotaMonthly(quota)
                .calcUsed(used)
                .remaining(Math.max(0, quota - used))
                .features(parseFeatures(row.getFeatures()));
        if (row.getEndsAt() != null) {
            subscription.endsAt(row.getEndsAt());
        }
        return subscription;
    }

    private Map<String, Boolean> parseFeatures(String raw) {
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

    private static AdminTenant toTenant(AdminTenantRow row) {
        int quota = row.getCalcQuota() == null ? 0 : row.getCalcQuota();
        int used = row.getUsedCalcCount() == null ? 0 : row.getUsedCalcCount();
        AdminTenant model = new AdminTenant()
                .id(PublicId.encode(TENANT_ID_PREFIX, row.getId()))
                .code(row.getCode())
                .name(row.getName())
                .status(STATUS_SUSPENDED.equals(row.getStatus())
                        ? AdminTenant.StatusEnum.SUSPENDED : AdminTenant.StatusEnum.ACTIVE)
                .calcQuotaMonthly(quota)
                .calcUsed(used)
                .remaining(Math.max(0, quota - used))
                .memberCount(row.getMemberCount() == null ? 0 : row.getMemberCount())
                .createdAt(row.getCreatedAt());
        if (row.getPlanCode() != null) {
            model.planCode(row.getPlanCode());
        }
        if (row.getPlanName() != null) {
            model.planName(row.getPlanName());
        }
        if (row.getQuotaOverride() != null) {
            model.quotaOverride(row.getQuotaOverride());
        }
        if (row.getStartsAt() != null) {
            model.startsAt(row.getStartsAt());
        }
        if (row.getEndsAt() != null) {
            model.endsAt(row.getEndsAt());
        }
        return model;
    }

    private static TeamMember toMember(TeamMemberView row) {
        return new TeamMember()
                .id(PublicId.encode(MEMBERSHIP_ID_PREFIX, row.getMembershipId()))
                .userId(PublicId.encode(USER_ID_PREFIX, row.getUserId()))
                .email(row.getEmail())
                .displayName(row.getDisplayName())
                .roleCode(row.getRoleCode())
                .roleName(row.getRoleName())
                .status(TeamMember.StatusEnum.fromValue(row.getStatus()))
                .joinedAt(row.getCreatedAt());
    }

    private static SubscriptionRecord toSubscriptionRecord(SubscriptionRecordRow row) {
        int quota = row.getCalcQuota() == null ? 0 : row.getCalcQuota();
        SubscriptionRecord record = new SubscriptionRecord()
                .tenantId(PublicId.encode(TENANT_ID_PREFIX, row.getTenantId()))
                .tenantCode(row.getTenantCode())
                .tenantName(row.getTenantName())
                .planCode(row.getPlanCode())
                .planName(row.getPlanName())
                .status("ACTIVE".equals(row.getStatus())
                        ? SubscriptionRecord.StatusEnum.ACTIVE : SubscriptionRecord.StatusEnum.EXPIRED)
                .calcQuotaMonthly(quota)
                .calcUsed(row.getUsedCalcCount() == null ? 0 : row.getUsedCalcCount())
                .startsAt(row.getStartsAt());
        if (row.getEndsAt() != null) {
            record.endsAt(row.getEndsAt());
        }
        return record;
    }

    static void requirePlatformAdmin(AuthUser actor) {
        if (actor == null || !actor.platformAdmin()) {
            throw new ApiException(ErrorCode.FORBIDDEN, "仅平台管理员可执行该操作");
        }
    }

    private static long decodeTenantId(String rawId) {
        try {
            return PublicId.decode(TENANT_ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw validation("id", "租户标识格式无效");
        }
    }

    private static String normalizeLike(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeTenantStatusFilter(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank() || "ALL".equalsIgnoreCase(rawStatus.trim())) {
            return null;
        }
        String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalized) && !"SUSPENDED".equals(normalized)) {
            throw validation("status", "status 仅支持 ALL、ACTIVE 或 SUSPENDED");
        }
        return normalized;
    }

    private static String normalizePlanCode(String rawPlanCode) {
        if (rawPlanCode == null || rawPlanCode.isBlank()) {
            return null;
        }
        return rawPlanCode.trim().toLowerCase(Locale.ROOT);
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

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
