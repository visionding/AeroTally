package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.MeApi;
import com.aerotally.iam.generated.model.MeResponse;
import com.aerotally.iam.generated.model.MeResult;
import com.aerotally.iam.service.AuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController implements MeApi {

    private final AuthService authService;

    public MeController(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public ResponseEntity<MeResult> getCurrentUser() {
        AuthUser currentUser = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        MeResponse me = authService.me(currentUser);
        return ResponseEntity.ok(new MeResult("OK", "success", me, TraceContext.currentTraceId()));
    }
}
