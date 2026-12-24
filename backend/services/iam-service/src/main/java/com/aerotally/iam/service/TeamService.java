package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.TenantMember;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.RefreshTokenMapper;
import com.aerotally.iam.domain.mapper.RoleMapper;
import com.aerotally.iam.domain.mapper.TeamMemberView;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.generated.model.AddTeamMemberRequest;
import com.aerotally.iam.generated.model.AddTeamMemberResponse;
import com.aerotally.iam.generated.model.TeamMember;
import com.aerotally.iam.generated.model.TeamMemberList;
import com.aerotally.iam.generated.model.UpdateTeamMemberRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

/**
 * Tenant team management: list/add/update members with last-admin and self-protection rules.
 */
@Service
public class TeamService {

    private static final String MEMBERSHIP_ID_PREFIX = "tm";
    private static final String USER_ID_PREFIX = "usr";
    private static final String ROLE_TENANT_ADMIN = "TENANT_ADMIN";
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_DISABLED = "DISABLED";

    private final UserAccountMapper userAccountMapper;
    private final TenantMemberMapper tenantMemberMapper;
    private final RoleMapper roleMapper;
    private final RefreshTokenMapper refreshTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;

    public TeamService(UserAccountMapper userAccountMapper,
                       TenantMemberMapper tenantMemberMapper,
                       RoleMapper roleMapper,
                       RefreshTokenMapper refreshTokenMapper,
                       PasswordEncoder passwordEncoder,
                       TransactionTemplate transactionTemplate) {
        this.userAccountMapper = userAccountMapper;
        this.tenantMemberMapper = tenantMemberMapper;
        this.roleMapper = roleMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = transactionTemplate;
    }

    public TeamMemberList listMembers(AuthUser actor) {
        long tenantId = requireTenant(actor);
        List<TeamMember> items = tenantMemberMapper.findMembersByTenant(tenantId).stream()
                .map(TeamService::toModel)
                .toList();
        return new TeamMemberList().items(items);
    }

    public AddTeamMemberResponse addMember(AuthUser actor, AddTeamMemberRequest request) {
        long tenantId = requireTenant(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String email = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase(Locale.ROOT);
        if (email.isBlank() || email.length() > 254) {
            throw validation("email", "邮箱格式无效");
        }
        String displayName = request.getDisplayName() == null ? "" : request.getDisplayName().trim();
        if (displayName.isEmpty() || displayName.length() > 100) {
            throw validation("displayName", "姓名必填且不超过 100 个字符");
        }
        String roleCode = request.getRoleCode() == null ? "" : request.getRoleCode().getValue();
        Long roleId = roleMapper.findTenantRoleIdByCode(roleCode);
        if (roleId == null) {
            throw validation("roleCode", "角色不存在");
        }
        UserAccount existing = userAccountMapper.selectOne(new LambdaQueryWrapper<UserAccount>()
                .eq(UserAccount::getEmail, email));
        if (existing != null) {
            throw new ApiException(ErrorCode.CONFLICT, "该邮箱已被使用",
                    List.of(new FieldIssue("email", "该邮箱已被使用")));
        }
        String initialPassword = PasswordGenerator.generate();
        String passwordHash = passwordEncoder.encode(initialPassword);
        try {
            TeamMemberView created = transactionTemplate.execute(status -> {
                UserAccount user = new UserAccount();
                user.setEmail(email);
                user.setPasswordHash(passwordHash);
                user.setDisplayName(displayName);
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
                return tenantMemberMapper.findMemberByTenantAndId(tenantId, member.getId());
            });
            if (created == null) {
                throw new ApiException(ErrorCode.INTERNAL_ERROR, "创建成员失败");
            }
            return new AddTeamMemberResponse().member(toModel(created)).initialPassword(initialPassword);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "该邮箱已被使用",
                    List.of(new FieldIssue("email", "该邮箱已被使用")));
        }
    }

    public TeamMember updateMember(AuthUser actor, String rawMembershipId, UpdateTeamMemberRequest request) {
        long tenantId = requireTenant(actor);
        long membershipId = decodeMembershipId(rawMembershipId);
        if (request == null || (request.getRoleCode() == null && request.getStatus() == null)) {
            throw validation("request", "至少提供 roleCode 或 status 之一");
        }
        TeamMemberView existing = tenantMemberMapper.findMemberByTenantAndId(tenantId, membershipId);
        if (existing == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "成员不存在");
        }
        String newRoleCode = request.getRoleCode() == null
                ? existing.getRoleCode() : request.getRoleCode().getValue();
        String newStatus = request.getStatus() == null
                ? existing.getStatus() : request.getStatus().getValue();
        Long newRoleId = roleMapper.findTenantRoleIdByCode(newRoleCode);
        if (newRoleId == null) {
            throw validation("roleCode", "角色不存在");
        }
        boolean roleChanged = !newRoleCode.equals(existing.getRoleCode());
        boolean statusChanged = !newStatus.equals(existing.getStatus());
        if (!roleChanged && !statusChanged) {
            return toModel(existing);
        }
        if (existing.getUserId() != null && existing.getUserId().equals(actor.userId())) {
            if (STATUS_DISABLED.equals(newStatus)) {
                throw new ApiException(ErrorCode.CONFLICT, "不能禁用自己的账号");
            }
            if (roleChanged) {
                throw new ApiException(ErrorCode.CONFLICT, "不能修改自己的角色");
            }
        }
        boolean losesActiveAdmin = ROLE_TENANT_ADMIN.equals(existing.getRoleCode())
                && STATUS_ACTIVE.equals(existing.getStatus())
                && (!ROLE_TENANT_ADMIN.equals(newRoleCode) || !STATUS_ACTIVE.equals(newStatus));
        if (losesActiveAdmin && tenantMemberMapper.countOtherActiveTenantAdmins(tenantId, membershipId) == 0) {
            throw new ApiException(ErrorCode.LAST_TENANT_ADMIN, "租户至少保留一名启用中的租户管理员");
        }
        transactionTemplate.executeWithoutResult(status -> {
            if (roleChanged) {
                tenantMemberMapper.updateRole(membershipId, tenantId, newRoleId);
            }
            if (statusChanged) {
                tenantMemberMapper.updateStatus(membershipId, tenantId, newStatus);
            }
            boolean revokeSessions = roleChanged || STATUS_DISABLED.equals(newStatus);
            if (revokeSessions) {
                userAccountMapper.incrementTokenVersion(existing.getUserId());
                refreshTokenMapper.revokeByMembership(membershipId, OffsetDateTime.now(ZoneOffset.UTC));
            }
        });
        TeamMemberView updated = tenantMemberMapper.findMemberByTenantAndId(tenantId, membershipId);
        return toModel(updated == null ? existing : updated);
    }

    private static TeamMember toModel(TeamMemberView row) {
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

    private static long requireTenant(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "当前会话未绑定租户");
        }
        return actor.tenantId();
    }

    private static long decodeMembershipId(String raw) {
        try {
            return PublicId.decode(MEMBERSHIP_ID_PREFIX, raw);
        } catch (IllegalArgumentException ex) {
            throw validation("id", "成员标识格式无效");
        }
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
