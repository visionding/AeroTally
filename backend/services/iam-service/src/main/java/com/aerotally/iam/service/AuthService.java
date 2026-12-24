package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.jwt.JwtClaims;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.MembershipView;
import com.aerotally.iam.domain.mapper.PermissionMapper;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.generated.model.AuthSession;
import com.aerotally.iam.generated.model.LoginResponse;
import com.aerotally.iam.generated.model.MeResponse;
import com.aerotally.iam.generated.model.TenantOption;
import com.aerotally.iam.generated.model.TenantRef;
import com.aerotally.iam.generated.model.UserSummary;
import com.aerotally.iam.token.JwtService;
import com.aerotally.iam.token.LoginAttemptService;
import com.aerotally.iam.token.RefreshTokenService;
import com.aerotally.iam.token.RevocationStore;
import com.aerotally.iam.token.SelectionTokenStore;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Authentication flows: password login, tenant selection, refresh rotation and logout.
 */
@Service
public class AuthService {

    public static final String PLATFORM_ADMIN_ROLE = "PLATFORM_ADMIN";
    private static final String USER_ID_PREFIX = "usr";
    // Valid BCrypt hash used only to equalize timing when the account is absent or has no password hash.
    static final String DUMMY_BCRYPT_HASH = "$2a$10$1dmCWQ.I6Ev.sX4BmRRs9u8IKKovcxrEowsqHXw9zy2ha9Fl3nHL.";
    private static final String TENANT_ID_PREFIX = "tn";
    private static final String MEMBERSHIP_ID_PREFIX = "tm";

    private final UserAccountMapper userAccountMapper;
    private final TenantMemberMapper tenantMemberMapper;
    private final PermissionMapper permissionMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final SelectionTokenStore selectionTokenStore;
    private final RevocationStore revocationStore;
    private final LoginAttemptService loginAttemptService;
    private final AuthProperties properties;
    private final AuditLogService auditLogService;

    public AuthService(UserAccountMapper userAccountMapper,
                       TenantMemberMapper tenantMemberMapper,
                       PermissionMapper permissionMapper,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       SelectionTokenStore selectionTokenStore,
                       RevocationStore revocationStore,
                       LoginAttemptService loginAttemptService,
                       AuthProperties properties,
                       AuditLogService auditLogService) {
        this.userAccountMapper = userAccountMapper;
        this.tenantMemberMapper = tenantMemberMapper;
        this.permissionMapper = permissionMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.selectionTokenStore = selectionTokenStore;
        this.revocationStore = revocationStore;
        this.loginAttemptService = loginAttemptService;
        this.properties = properties;
        this.auditLogService = auditLogService;
    }

    public record LoginOutcome(LoginResponse response, String refreshToken) {
    }

    public record SessionOutcome(AuthSession session, String refreshToken) {
    }

    public LoginOutcome login(String rawEmail, String password, String tenantCode, String clientIp) {
        String email = normalizeEmail(rawEmail);
        Optional<Long> lockMinutes = loginAttemptService.lockRemainingMinutes(email, clientIp);
        if (lockMinutes.isPresent()) {
            recordLoginFailure(email, clientIp, null, "ACCOUNT_LOCKED");
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED,
                    "账号已锁定，请在 " + lockMinutes.get() + " 分钟后重试");
        }

        UserAccount user = findUserByEmail(email);
        String passwordHash = user != null && user.getPasswordHash() != null
                ? user.getPasswordHash() : DUMMY_BCRYPT_HASH;
        boolean passwordMatches = passwordEncoder.matches(password, passwordHash);
        boolean matches = user != null && user.getPasswordHash() != null && passwordMatches;
        if (!matches || !"ACTIVE".equals(user.getStatus())) {
            loginAttemptService.recordFailure(email, clientIp);
            recordLoginFailure(email, clientIp, user, "INVALID_CREDENTIALS");
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "邮箱或密码错误");
        }
        loginAttemptService.clear(email, clientIp);
        return completeLogin(user, tenantCode, clientIp, Map.of());
    }

    /**
     * Completes login for an identity already verified by an external OIDC provider.
     * Accounts are never auto-provisioned: the verified email must match an active local account.
     */
    public LoginOutcome ssoLogin(String rawEmail, String providerCode, String clientIp) {
        String email = normalizeEmail(rawEmail);
        UserAccount user = findUserByEmail(email);
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            recordLoginFailure(email, clientIp, user, "SSO_ACCOUNT_UNAVAILABLE");
            throw new ApiException(ErrorCode.FORBIDDEN, "单点登录账号未开通或已停用，请联系管理员");
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("authMethod", "SSO");
        extra.put("provider", providerCode);
        return completeLogin(user, null, clientIp, extra);
    }

    private LoginOutcome completeLogin(UserAccount user, String tenantCode, String clientIp,
                                       Map<String, Object> auditExtra) {
        String email = user.getEmail();
        if (Boolean.TRUE.equals(user.getPlatformAdmin())) {
            recordLoginSuccess(user, null, null, clientIp, true, auditExtra);
            return platformAdminLogin(user);
        }

        List<MembershipView> memberships = tenantMemberMapper.findActiveMemberships(user.getId());
        if (memberships.isEmpty()) {
            recordLoginFailure(email, clientIp, user, "TENANT_DISABLED");
            throw new ApiException(ErrorCode.TENANT_DISABLED, "未加入任何可用租户，请联系管理员");
        }

        if (tenantCode != null && !tenantCode.isBlank()) {
            MembershipView selected = memberships.stream()
                    .filter(m -> m.getTenantCode().equalsIgnoreCase(tenantCode.trim()))
                    .findFirst()
                    .orElseThrow(() -> {
                        recordLoginFailure(email, clientIp, user, "TENANT_DISABLED");
                        return new ApiException(ErrorCode.TENANT_DISABLED, "租户不可用，请联系管理员");
                    });
            if (!selected.tenantActive()) {
                recordLoginFailure(email, clientIp, user, "TENANT_DISABLED");
                throw new ApiException(ErrorCode.TENANT_DISABLED, "租户已停用，请联系管理员");
            }
            recordLoginSuccess(user, selected.getTenantId(), selected.getTenantCode(), clientIp, false, auditExtra);
            return tenantLogin(user, selected);
        }

        List<MembershipView> activeMemberships = memberships.stream().filter(MembershipView::tenantActive).toList();
        if (activeMemberships.isEmpty()) {
            recordLoginFailure(email, clientIp, user, "TENANT_DISABLED");
            throw new ApiException(ErrorCode.TENANT_DISABLED, "租户已停用，请联系管理员");
        }
        if (activeMemberships.size() == 1) {
            MembershipView selected = activeMemberships.get(0);
            recordLoginSuccess(user, selected.getTenantId(), selected.getTenantCode(), clientIp, false, auditExtra);
            return tenantLogin(user, selected);
        }

        Map<String, Object> selectionDetail = new LinkedHashMap<>();
        selectionDetail.put("email", email);
        selectionDetail.put("clientIp", clientIp);
        selectionDetail.put("tenantCount", activeMemberships.size());
        selectionDetail.putAll(auditExtra);
        auditLogService.record(null, user.getId(), "login.selection_required", "user",
                PublicId.encode(USER_ID_PREFIX, user.getId()), AuditLogService.RESULT_SUCCESS, selectionDetail);
        List<Long> membershipIds = activeMemberships.stream().map(MembershipView::getMembershipId).toList();
        JwtService.SelectionToken selection = jwtService.issueSelectionToken(user.getId(), membershipIds);
        selectionTokenStore.store(selection.jwtId(), properties.getSelectionTtl());
        List<TenantOption> tenants = activeMemberships.stream()
                .map(m -> new TenantOption()
                        .membershipId(PublicId.encode(MEMBERSHIP_ID_PREFIX, m.getMembershipId()))
                        .tenantCode(m.getTenantCode())
                        .tenantName(m.getTenantName())
                        .roleCode(m.getRoleCode()))
                .toList();
        LoginResponse response = new LoginResponse(true)
                .selectionToken(selection.token())
                .tenants(tenants);
        return new LoginOutcome(response, null);
    }

    public SessionOutcome selectTenant(String selectionToken, String rawMembershipId) {
        return selectTenant(selectionToken, rawMembershipId, null);
    }

    public SessionOutcome selectTenant(String selectionToken, String rawMembershipId, String clientIp) {
        long membershipId = decodeMembershipId(rawMembershipId);
        Jwt jwt;
        try {
            jwt = jwtService.decodeSelectionToken(selectionToken);
        } catch (JwtException ex) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "选择凭证无效或已过期，请重新登录");
        }
        if (!JwtClaims.AUDIENCE_TENANT_SELECT.equals(audienceOf(jwt))) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "选择凭证无效或已过期，请重新登录");
        }
        long userId = Long.parseLong(jwt.getSubject());
        if (!membershipIdsOf(jwt).contains(membershipId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "选择凭证无效或已过期，请重新登录");
        }
        UserAccount user = userAccountMapper.selectById(userId);
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "登录已失效，请重新登录");
        }
        MembershipView membership = tenantMemberMapper.findActiveMemberships(userId).stream()
                .filter(m -> Objects.equals(m.getMembershipId(), membershipId))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "选择凭证无效或已过期，请重新登录"));
        if (!membership.tenantActive()) {
            throw new ApiException(ErrorCode.TENANT_DISABLED, "租户已停用，请联系管理员");
        }
        if (!selectionTokenStore.consume(jwt.getId())) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "选择凭证已失效，请重新登录");
        }
        recordLoginSuccess(user, membership.getTenantId(), membership.getTenantCode(), clientIp, false);
        return issueSession(user, membership);
    }

    public SessionOutcome refresh(String rawRefreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(rawRefreshToken);
        UserAccount user = userAccountMapper.selectById(rotation.userId());
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "登录已失效，请重新登录");
        }

        if (rotation.tenantId() == null || rotation.membershipId() == null) {
            if (!Boolean.TRUE.equals(user.getPlatformAdmin())) {
                throw new ApiException(ErrorCode.UNAUTHORIZED, "会话已失效，请重新登录");
            }
            List<String> permissions = permissionMapper.findCodesByRoleCode(PLATFORM_ADMIN_ROLE);
            String accessToken = jwtService.issueAccessToken(user, null, permissions);
            MeResponse me = buildMe(user, null, List.of(PLATFORM_ADMIN_ROLE), permissions);
            return new SessionOutcome(
                    new AuthSession().accessToken(accessToken).tokenType("Bearer")
                            .expiresIn(jwtService.accessTtl().getSeconds()).me(me),
                    rotation.rawToken());
        }

        MembershipView membership = tenantMemberMapper.findActiveMemberships(user.getId()).stream()
                .filter(m -> Objects.equals(m.getMembershipId(), rotation.membershipId()))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "会话已失效，请重新登录"));
        if (!membership.tenantActive()) {
            throw new ApiException(ErrorCode.TENANT_DISABLED, "租户已停用，请联系管理员");
        }
        List<String> permissions = permissionMapper.findCodesByRoleCode(membership.getRoleCode());
        String accessToken = jwtService.issueAccessToken(user, membership, permissions);
        MeResponse me = buildMe(user, membership, List.of(membership.getRoleCode()), permissions);
        return new SessionOutcome(
                new AuthSession().accessToken(accessToken).tokenType("Bearer")
                        .expiresIn(jwtService.accessTtl().getSeconds()).me(me),
                rotation.rawToken());
    }

    public void logout(AuthUser user, String jwtId, Instant expiresAt, String rawRefreshToken) {
        if (expiresAt != null) {
            Duration remaining = Duration.between(Instant.now(), expiresAt);
            revocationStore.revoke(jwtId, remaining);
        }
        refreshTokenService.revokeByRaw(rawRefreshToken);
    }

    public MeResponse me(AuthUser authUser) {
        UserAccount user = userAccountMapper.selectById(authUser.userId());
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "登录已失效，请重新登录");
        }
        if (authUser.tenantId() == null) {
            return buildMe(user, null, authUser.roles(), authUser.permissions());
        }
        MembershipView membership = tenantMemberMapper.findActiveMemberships(user.getId()).stream()
                .filter(m -> Objects.equals(m.getTenantId(), authUser.tenantId()))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "会话已失效，请重新登录"));
        if (!membership.tenantActive()) {
            throw new ApiException(ErrorCode.TENANT_DISABLED, "租户已停用，请联系管理员");
        }
        return buildMe(user, membership, authUser.roles(), authUser.permissions());
    }

    private void recordLoginFailure(String email, String clientIp, UserAccount user, String reason) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("email", email);
        if (clientIp != null) {
            detail.put("clientIp", clientIp);
        }
        detail.put("reason", reason);
        auditLogService.record(null, user == null ? null : user.getId(), "login.failure", "user",
                user == null ? null : PublicId.encode(USER_ID_PREFIX, user.getId()),
                AuditLogService.RESULT_FAILURE, detail);
    }

    private void recordLoginSuccess(UserAccount user, Long tenantId, String tenantCode,
                                    String clientIp, boolean platformAdmin) {
        recordLoginSuccess(user, tenantId, tenantCode, clientIp, platformAdmin, Map.of());
    }

    private void recordLoginSuccess(UserAccount user, Long tenantId, String tenantCode,
                                    String clientIp, boolean platformAdmin, Map<String, Object> extra) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("email", user.getEmail());
        if (clientIp != null) {
            detail.put("clientIp", clientIp);
        }
        if (tenantCode != null) {
            detail.put("tenantCode", tenantCode);
        }
        detail.put("platformAdmin", platformAdmin);
        if (extra != null) {
            detail.putAll(extra);
        }
        auditLogService.record(tenantId, user.getId(), "login.success", "user",
                PublicId.encode(USER_ID_PREFIX, user.getId()), AuditLogService.RESULT_SUCCESS, detail);
    }

    private LoginOutcome platformAdminLogin(UserAccount user) {
        List<String> permissions = permissionMapper.findCodesByRoleCode(PLATFORM_ADMIN_ROLE);
        String accessToken = jwtService.issueAccessToken(user, null, permissions);
        RefreshTokenService.Issued refresh = refreshTokenService.issue(user.getId(), null, null);
        MeResponse me = buildMe(user, null, List.of(PLATFORM_ADMIN_ROLE), permissions);
        LoginResponse response = new LoginResponse(false)
                .tokenType("Bearer")
                .accessToken(accessToken)
                .expiresIn(jwtService.accessTtl().getSeconds())
                .me(me);
        return new LoginOutcome(response, refresh.rawToken());
    }

    private LoginOutcome tenantLogin(UserAccount user, MembershipView membership) {
        SessionOutcome session = issueSession(user, membership);
        LoginResponse response = new LoginResponse(false)
                .tokenType("Bearer")
                .accessToken(session.session().getAccessToken())
                .expiresIn(jwtService.accessTtl().getSeconds())
                .me(session.session().getMe());
        return new LoginOutcome(response, session.refreshToken());
    }

    private SessionOutcome issueSession(UserAccount user, MembershipView membership) {
        List<String> permissions = permissionMapper.findCodesByRoleCode(membership.getRoleCode());
        String accessToken = jwtService.issueAccessToken(user, membership, permissions);
        RefreshTokenService.Issued refresh = refreshTokenService.issue(
                user.getId(), membership.getTenantId(), membership.getMembershipId());
        MeResponse me = buildMe(user, membership, List.of(membership.getRoleCode()), permissions);
        AuthSession session = new AuthSession()
                .accessToken(accessToken)
                .tokenType("Bearer")
                .expiresIn(jwtService.accessTtl().getSeconds())
                .me(me);
        return new SessionOutcome(session, refresh.rawToken());
    }

    private MeResponse buildMe(UserAccount user, MembershipView membership, List<String> roles, List<String> permissions) {
        UserSummary summary = new UserSummary()
                .id(PublicId.encode(USER_ID_PREFIX, user.getId()))
                .email(user.getEmail())
                .displayName(user.getDisplayName())
                .platformAdmin(Boolean.TRUE.equals(user.getPlatformAdmin()));
        MeResponse me = new MeResponse()
                .user(summary)
                .roles(roles == null ? List.of() : List.copyOf(roles))
                .permissions(permissions == null ? List.of() : List.copyOf(permissions));
        if (membership != null) {
            me.tenant(new TenantRef()
                    .id(PublicId.encode(TENANT_ID_PREFIX, membership.getTenantId()))
                    .code(membership.getTenantCode())
                    .name(membership.getTenantName())
                    .status(membership.getTenantStatus()));
        }
        return me;
    }

    private UserAccount findUserByEmail(String email) {
        return userAccountMapper.selectOne(new LambdaQueryWrapper<UserAccount>()
                .eq(UserAccount::getEmail, email));
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private long decodeMembershipId(String raw) {
        try {
            return PublicId.decode(MEMBERSHIP_ID_PREFIX, raw);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("membershipId", "租户成员标识无效");
        }
    }

    private String audienceOf(Jwt jwt) {
        List<String> audience = jwt.getAudience();
        return audience == null || audience.isEmpty() ? "" : audience.get(0);
    }

    private List<Long> membershipIdsOf(Jwt jwt) {
        Object raw = jwt.getClaim(JwtClaims.MEMBERSHIP_IDS);
        if (!(raw instanceof Collection<?> collection)) {
            return List.of();
        }
        List<Long> result = new ArrayList<>(collection.size());
        for (Object item : collection) {
            if (item instanceof Number number) {
                result.add(number.longValue());
            } else if (item != null) {
                result.add(Long.parseLong(item.toString()));
            }
        }
        return result;
    }
}
