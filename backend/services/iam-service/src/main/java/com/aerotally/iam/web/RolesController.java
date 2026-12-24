package com.aerotally.iam.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.iam.generated.api.RolesApi;
import com.aerotally.iam.generated.model.RoleListResult;
import com.aerotally.iam.service.RoleService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RolesController implements RolesApi {

    private final RoleService roleService;

    public RolesController(RoleService roleService) {
        this.roleService = roleService;
    }

    @Override
    public ResponseEntity<RoleListResult> listRoles(String scope) {
        RoleListResult body = new RoleListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(roleService.listRoles(scope));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
