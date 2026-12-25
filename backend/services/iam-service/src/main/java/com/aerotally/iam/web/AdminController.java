package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.AdminApi;
import com.aerotally.iam.generated.model.CreatePlatformUserRequest;
import com.aerotally.iam.generated.model.CreatePlatformUserResult;
import com.aerotally.iam.generated.model.CreateTenantRequest;
import com.aerotally.iam.generated.model.CreateTenantResult;
import com.aerotally.iam.generated.model.DashboardSummaryResult;
import com.aerotally.iam.generated.model.PlatformUserPageResult;
import com.aerotally.iam.generated.model.PlatformUserResult;
import com.aerotally.iam.generated.model.ResetPlatformUserPasswordResult;
import com.aerotally.iam.generated.model.SubscriptionResult;
import com.aerotally.iam.generated.model.TeamMemberList;
import com.aerotally.iam.generated.model.TeamMemberListResult;
import com.aerotally.iam.generated.model.TenantPageResult;
import com.aerotally.iam.generated.model.TenantResult;
import com.aerotally.iam.generated.model.UpdatePlatformUserRequest;
import com.aerotally.iam.generated.model.UpdateTenantRequest;
import com.aerotally.iam.generated.model.UpdateTenantSubscriptionRequest;
import com.aerotally.iam.service.AdminTenantService;
import com.aerotally.iam.service.MonitorService;
import com.aerotally.iam.service.PlatformAdminService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasAuthority('tenant:manage')")
public class AdminController implements AdminApi {

    private final AdminTenantService adminTenantService;
    private final PlatformAdminService platformAdminService;
    private final MonitorService monitorService;

    public AdminController(AdminTenantService adminTenantService,
                           PlatformAdminService platformAdminService,
                           MonitorService monitorService) {
        this.adminTenantService = adminTenantService;
        this.platformAdminService = platformAdminService;
        this.monitorService = monitorService;
    }

    @Override
    @PreAuthorize("hasAuthority('monitor:read')")
    public ResponseEntity<DashboardSummaryResult> getAdminDashboardSummary() {
        return ResponseEntity.ok(monitorService.dashboardSummary());
    }

    @Override
    public ResponseEntity<TenantPageResult> listTenants(String q, String status, String planCode,
                                                       Integer page, Integer size) {
        TenantPageResult body = new TenantPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminTenantService.listTenants(currentUser(), q, status, planCode, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<CreateTenantResult> createTenant(CreateTenantRequest createTenantRequest) {
        CreateTenantResult body = new CreateTenantResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminTenantService.createTenant(currentUser(), createTenantRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<TenantResult> getTenant(String id) {
        TenantResult body = new TenantResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminTenantService.getTenant(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<TenantResult> updateTenant(String id, UpdateTenantRequest updateTenantRequest) {
        TenantResult body = new TenantResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminTenantService.updateTenant(currentUser(), id, updateTenantRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<SubscriptionResult> updateTenantSubscription(
            String id, UpdateTenantSubscriptionRequest updateTenantSubscriptionRequest) {
        SubscriptionResult body = new SubscriptionResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminTenantService.updateTenantSubscription(
                currentUser(), id, updateTenantSubscriptionRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<TeamMemberListResult> listTenantMembers(String id) {
        TeamMemberListResult body = new TeamMemberListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(new TeamMemberList().items(adminTenantService.listTenantMembers(currentUser(), id)));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<PlatformUserPageResult> listPlatformUsers(String q, String status,
                                                                   Integer page, Integer size) {
        PlatformUserPageResult body = new PlatformUserPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(platformAdminService.listPlatformUsers(currentUser(), q, status, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<CreatePlatformUserResult> createPlatformUser(
            CreatePlatformUserRequest createPlatformUserRequest) {
        CreatePlatformUserResult body = new CreatePlatformUserResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(platformAdminService.createPlatformUser(currentUser(), createPlatformUserRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<PlatformUserResult> updatePlatformUser(
            String id, UpdatePlatformUserRequest updatePlatformUserRequest) {
        PlatformUserResult body = new PlatformUserResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(platformAdminService.updatePlatformUser(currentUser(), id, updatePlatformUserRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<ResetPlatformUserPasswordResult> resetPlatformUserPassword(String id) {
        ResetPlatformUserPasswordResult body = new ResetPlatformUserPasswordResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(platformAdminService.resetPlatformUserPassword(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
