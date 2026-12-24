package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.iam.domain.mapper.PermissionMapper;
import com.aerotally.iam.domain.mapper.RoleMapper;
import com.aerotally.iam.generated.model.Role;
import com.aerotally.iam.generated.model.RoleList;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class RoleService {

    private final RoleMapper roleMapper;
    private final PermissionMapper permissionMapper;

    public RoleService(RoleMapper roleMapper, PermissionMapper permissionMapper) {
        this.roleMapper = roleMapper;
        this.permissionMapper = permissionMapper;
    }

    public RoleList listRoles(String rawScope) {
        String scope = rawScope == null || rawScope.isBlank()
                ? "tenant" : rawScope.trim().toLowerCase(Locale.ROOT);
        String dbScope = switch (scope) {
            case "tenant" -> "TENANT";
            case "platform" -> "PLATFORM";
            default -> throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue("scope", "scope 仅支持 tenant 或 platform")));
        };
        List<Role> roles = roleMapper.findByScope(dbScope).stream()
                .map(row -> new Role()
                        .code(row.getCode())
                        .name(row.getName())
                        .scope(Role.ScopeEnum.fromValue(row.getScope()))
                        .permissions(permissionMapper.findCodesByRoleCode(row.getCode())))
                .toList();
        return new RoleList().items(roles);
    }
}
