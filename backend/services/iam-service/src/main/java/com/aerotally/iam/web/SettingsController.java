package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.SettingsApi;
import com.aerotally.iam.generated.model.SystemSettingsResult;
import com.aerotally.iam.generated.model.UpdateSettingsRequest;
import com.aerotally.iam.service.SystemSettingService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasAuthority('setting:manage')")
public class SettingsController implements SettingsApi {

    private final SystemSettingService systemSettingService;

    public SettingsController(SystemSettingService systemSettingService) {
        this.systemSettingService = systemSettingService;
    }

    @Override
    public ResponseEntity<SystemSettingsResult> getSettings() {
        SystemSettingsResult body = new SystemSettingsResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(systemSettingService.get());
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<SystemSettingsResult> updateSettings(UpdateSettingsRequest updateSettingsRequest) {
        SystemSettingsResult body = new SystemSettingsResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(systemSettingService.update(currentUser(), updateSettingsRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
