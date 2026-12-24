package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.TeamInvitationEntity;
import com.aerotally.iam.domain.entity.TenantMember;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.RoleMapper;
import com.aerotally.iam.domain.mapper.TeamInvitationMapper;
import com.aerotally.iam.domain.mapper.TeamInvitationView;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.generated.model.AcceptInvitationRequest;
import com.aerotally.iam.generated.model.AcceptInvitationResponse;
import com.aerotally.iam.generated.model.CreateTeamInvitationRequest;
import com.aerotally.iam.generated.model.CreateTeamInvitationResponse;
import com.aerotally.iam.generated.model.TeamInvitation;
import com.aerotally.iam.generated.model.TeamInvitationList;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Email invitation links for tenant membership: create/list/revoke and public accept with password setup.
 * Only the SHA-256 hash of the invitation token is persisted; the raw token is returned once at creation.
 */
@Service
public class InvitationService {

    private static final String INVITATION_ID_PREFIX = "inv";
    private static final String TOKEN_PREFIX = "atl_inv_";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_ACCEPTED = "ACCEPTED";
    private static final String STATUS_REVOKED = "REVOKED";
    private static final String STATUS_EXPIRED = "EXPIRED";
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final Duration INVITATION_TTL = Duration.ofDays(7);
    private static final int TOKEN_BYTES = 32;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TeamInvitationMapper invitationMapper;
    private final RoleMapper roleMapper;
    private final UserAccountMapper userAccountMapper;
    private final TenantMemberMapper tenantMemberMapper;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final InvitationMailSender invitationMailSender;
    private final AuditLogService auditLogService;

    public InvitationService(TeamInvitationMapper invitationMapper,
                             RoleMapper roleMapper,
                             UserAccountMapper userAccountMapper,
                             TenantMemberMapper tenantMemberMapper,
                             PasswordEncoder passwordEncoder,
                             TransactionTemplate transactionTemplate,
                             InvitationMailSender invitationMailSender,
                             AuditLogService auditLogService) {
        this.invitationMapper = invitationMapper;
        this.roleMapper = roleMapper;
        this.userAccountMapper = userAccountMapper;
        this.tenantMemberMapper = tenantMemberMapper;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = transactionTemplate;
        this.invitationMailSender = invitationMailSender;
        this.auditLogService = auditLogService;
    }

    public TeamInvitationList list(AuthUser actor) {
        long tenantId = requireTenant(actor);
        OffsetDateTime now = nowUtc();
        List<TeamInvitation> items = invitationMapper.findViewsByTenant(tenantId).stream()
                .map(view -> toModel(view, now))
                .toList();
        return new TeamInvitationList().items(items);
    }

    public CreateTeamInvitationResponse create(AuthUser actor, CreateTeamInvitationRequest request) {
        long tenantId = requireTenant(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String email = normalizeEmail(request.getEmail());
        String displayName = request.getDisplayName() == null ? "" : request.getDisplayName().trim();
        if (displayName.isEmpty() || displayName.length() > 100) {
            throw validation("displayName", "姓名必填且不超过 100 个字符");
        }
        String roleCode = request.getRoleCode() == null ? "" : request.getRoleCode().getValue();
        Long roleId = roleMapper.findTenantRoleIdByCode(roleCode);
        if (roleId == null) {
            throw validation("roleCode", "角色不存在");
        }
        if (userAccountMapper.selectOne(new LambdaQueryWrapper<UserAccount>()
                .eq(UserAccount::getEmail, email)) != null) {
            throw conflict("该邮箱已被使用", "email", "该邮箱已被使用");
        }
        OffsetDateTime now = nowUtc();
        Long pending = invitationMapper.selectCount(new LambdaQueryWrapper<TeamInvitationEntity>()
                .eq(TeamInvitationEntity::getTenantId, tenantId)
                .eq(TeamInvitationEntity::getEmail, email)
                .eq(TeamInvitationEntity::getStatus, STATUS_PENDING)
                .gt(TeamInvitationEntity::getExpiresAt, now));
        if (pending != null && pending > 0) {
            throw conflict("该邮箱已有待接受的邀请", "email", "该邮箱已有待接受的邀请");
        }
        String inviteToken = generateToken();
        TeamInvitationEntity entity = new TeamInvitationEntity();
        entity.setTenantId(tenantId);
        entity.setEmail(email);
        entity.setDisplayName(displayName);
        entity.setRoleId(roleId);
        entity.setTokenHash(ApiKeyService.sha256(inviteToken));
        entity.setStatus(STATUS_PENDING);
        entity.setExpiresAt(now.plus(INVITATION_TTL));
        entity.setCreatedBy(actor.userId());
        try {
            invitationMapper.insert(entity);
        } catch (DataIntegrityViolationException ex) {
            throw conflict("该邮箱已有待接受的邀请", "email", "该邮箱已有待接受的邀请");
        }
        TeamInvitationView view = invitationMapper.findViewById(tenantId, entity.getId());
        if (view == null) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "创建邀请失败");
        }
        String tenantName = invitationMapper.findTenantName(tenantId);
        UserAccount inviter = userAccountMapper.selectById(actor.userId());
        String inviterName = inviter != null && inviter.getDisplayName() != null
                && !inviter.getDisplayName().isBlank()
                ? inviter.getDisplayName() : "租户管理员";
        CreateTeamInvitationResponse.EmailDeliveryEnum emailDelivery = invitationMailSender.send(
                new InvitationMailSender.InvitationMail(
                        entity.getId(),
                        email,
                        displayName,
                        view.getRoleName(),
                        tenantName == null || tenantName.isBlank() ? "航筹 AeroTally" : tenantName,
                        inviterName,
                        invitationMailSender.buildInviteLink(inviteToken),
                        view.getExpiresAt()));
        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", email);
        auditDetail.put("roleCode", roleCode);
        auditDetail.put("roleName", view.getRoleName());
        auditDetail.put("emailDelivery", emailDelivery.getValue());
        auditLogService.record(tenantId, actor.userId(), "team.invitation.created", "team_invitation",
                PublicId.encode(INVITATION_ID_PREFIX, entity.getId()), AuditLogService.RESULT_SUCCESS, auditDetail);
        return new CreateTeamInvitationResponse()
                .invitation(toModel(view, now))
                .inviteToken(inviteToken)
                .emailDelivery(emailDelivery);
    }

    public TeamInvitation revoke(AuthUser actor, String rawInvitationId) {
        long tenantId = requireTenant(actor);
        long invitationId = decodeInvitationId(rawInvitationId);
        OffsetDateTime now = nowUtc();
        TeamInvitationView view = invitationMapper.findViewById(tenantId, invitationId);
        if (view == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "邀请不存在");
        }
        if (STATUS_EXPIRED.equals(view.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "邀请已过期");
        }
        if (!STATUS_PENDING.equals(view.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "仅待接受的邀请可以撤销");
        }
        if (!view.getExpiresAt().isAfter(now)) {
            invitationMapper.expireIfPendingPastDue(invitationId, now);
            throw new ApiException(ErrorCode.CONFLICT, "邀请已过期");
        }
        int updated = invitationMapper.revokeIfPendingAndUnexpired(invitationId, tenantId, now);
        if (updated == 0) {
            TeamInvitationView current = invitationMapper.findViewById(tenantId, invitationId);
            if (current != null && STATUS_PENDING.equals(current.getStatus())
                    && !current.getExpiresAt().isAfter(now)) {
                invitationMapper.expireIfPendingPastDue(invitationId, now);
                throw new ApiException(ErrorCode.CONFLICT, "邀请已过期");
            }
            throw new ApiException(ErrorCode.CONFLICT, "邀请状态已变化，请刷新后重试");
        }
        TeamInvitationView revoked = invitationMapper.findViewById(tenantId, invitationId);
        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", view.getEmail());
        auditDetail.put("roleCode", view.getRoleCode());
        auditLogService.record(tenantId, actor.userId(), "team.invitation.revoked", "team_invitation",
                PublicId.encode(INVITATION_ID_PREFIX, invitationId), AuditLogService.RESULT_SUCCESS, auditDetail);
        return toModel(revoked == null ? view : revoked, now);
    }

    public AcceptInvitationResponse accept(AcceptInvitationRequest request) {
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String token = request.getToken() == null ? "" : request.getToken().trim();
        if (token.length() < 16 || token.length() > 200) {
            throw validation("token", "邀请令牌无效");
        }
        String password = request.getPassword() == null ? "" : request.getPassword();
        validatePassword(password);
        TeamInvitationEntity invitation = invitationMapper.selectOne(new LambdaQueryWrapper<TeamInvitationEntity>()
                .eq(TeamInvitationEntity::getTokenHash, ApiKeyService.sha256(token)));
        if (invitation == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "邀请不存在或已失效");
        }
        OffsetDateTime now = nowUtc();
        if (STATUS_PENDING.equals(invitation.getStatus())) {
            if (invitation.getExpiresAt() == null || !invitation.getExpiresAt().isAfter(now)) {
                invitationMapper.expireIfPendingPastDue(invitation.getId(), now);
                throw new ApiException(ErrorCode.CONFLICT, "邀请已过期");
            }
        } else if (STATUS_ACCEPTED.equals(invitation.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "邀请已被使用");
        } else if (STATUS_REVOKED.equals(invitation.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "邀请已被撤销");
        } else {
            throw new ApiException(ErrorCode.CONFLICT, "邀请已过期");
        }
        if (userAccountMapper.selectOne(new LambdaQueryWrapper<UserAccount>()
                .eq(UserAccount::getEmail, invitation.getEmail())) != null) {
            throw conflict("该邮箱已被使用", "email", "该邮箱已被使用");
        }
        String passwordHash = passwordEncoder.encode(password);
        Long[] createdUserId = new Long[1];
        try {
            transactionTemplate.executeWithoutResult(status -> {
                int claimed = invitationMapper.acceptIfPendingAndUnexpired(invitation.getId(), now);
                if (claimed != 1) {
                    throw new ApiException(ErrorCode.CONFLICT, "邀请已失效，请重新获取邀请");
                }
                UserAccount user = new UserAccount();
                user.setEmail(invitation.getEmail());
                user.setPasswordHash(passwordHash);
                user.setDisplayName(invitation.getDisplayName());
                user.setStatus(STATUS_ACTIVE);
                user.setPlatformAdmin(false);
                user.setTokenVersion(1);
                userAccountMapper.insert(user);
                createdUserId[0] = user.getId();

                TenantMember member = new TenantMember();
                member.setTenantId(invitation.getTenantId());
                member.setUserId(user.getId());
                member.setRoleId(invitation.getRoleId());
                member.setStatus(STATUS_ACTIVE);
                tenantMemberMapper.insert(member);
            });
        } catch (DataIntegrityViolationException ex) {
            throw conflict("该邮箱已被使用", "email", "该邮箱已被使用");
        }
        String tenantCode = invitationMapper.findTenantCode(invitation.getTenantId());
        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", invitation.getEmail());
        auditDetail.put("tenantCode", tenantCode == null ? "" : tenantCode);
        auditLogService.record(invitation.getTenantId(), createdUserId[0], "team.invitation.accepted",
                "team_invitation", PublicId.encode(INVITATION_ID_PREFIX, invitation.getId()),
                AuditLogService.RESULT_SUCCESS, auditDetail);
        return new AcceptInvitationResponse(
                invitation.getEmail(),
                tenantCode == null ? "" : tenantCode,
                "邀请已接受，请使用新密码登录");
    }

    private static void validatePassword(String password) {
        if (password.length() < 8 || password.length() > 128) {
            throw validation("password", "密码长度需为 8–128 个字符");
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                hasLetter = true;
            } else if (c >= '0' && c <= '9') {
                hasDigit = true;
            }
        }
        if (!hasLetter || !hasDigit) {
            throw validation("password", "密码需同时包含字母与数字");
        }
    }

    private static TeamInvitation toModel(TeamInvitationView view, OffsetDateTime now) {
        String status = effectiveStatus(view.getStatus(), view.getExpiresAt(), now);
        return new TeamInvitation()
                .id(PublicId.encode(INVITATION_ID_PREFIX, view.getId()))
                .email(view.getEmail())
                .displayName(view.getDisplayName())
                .roleCode(TeamInvitation.RoleCodeEnum.fromValue(view.getRoleCode()))
                .roleName(view.getRoleName())
                .status(TeamInvitation.StatusEnum.fromValue(status))
                .expiresAt(view.getExpiresAt())
                .createdAt(view.getCreatedAt())
                .acceptedAt(view.getAcceptedAt());
    }

    private static String effectiveStatus(String status, OffsetDateTime expiresAt, OffsetDateTime now) {
        if (STATUS_PENDING.equals(status) && expiresAt != null && !expiresAt.isAfter(now)) {
            return STATUS_EXPIRED;
        }
        return status;
    }

    private static String normalizeEmail(String raw) {
        String email = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (email.isBlank() || email.length() > 254 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw validation("email", "邮箱格式无效");
        }
        return email;
    }

    private static String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static long requireTenant(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "当前会话未绑定租户");
        }
        return actor.tenantId();
    }

    private static long decodeInvitationId(String raw) {
        try {
            return PublicId.decode(INVITATION_ID_PREFIX, raw);
        } catch (IllegalArgumentException ex) {
            throw validation("id", "邀请标识格式无效");
        }
    }

    private static OffsetDateTime nowUtc() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }

    private static ApiException conflict(String message, String field, String fieldMessage) {
        return new ApiException(ErrorCode.CONFLICT, message, List.of(new FieldIssue(field, fieldMessage)));
    }
}
