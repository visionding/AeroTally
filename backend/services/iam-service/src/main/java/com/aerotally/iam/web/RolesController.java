package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.RolesApi;
import com.aerotally.iam.generated.model.RoleListResult;
import com.aerotally.iam.service.RoleService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@RestController
public class RolesController implements RolesApi {

    private final RoleService roleService;

    public RolesController(RoleService roleService) {
        this.roleService = roleService;
    }

    @Override
    public ResponseEntity<RoleListResult> listRoles(String scope) {
        String normalizedScope = scope == null ? "" : scope.trim().toLowerCase(Locale.ROOT);
        if ("platform".equals(normalizedScope)) {
            AuthUser caller = SecurityUtils.currentUser().orElse(null);
            if (caller == null || !caller.platformAdmin()) {
                throw new ApiException(ErrorCode.FORBIDDEN, "仅平台管理员可查看平台角色");
            }
        }
        RoleListResult body = new RoleListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(roleService.listRoles(scope));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
