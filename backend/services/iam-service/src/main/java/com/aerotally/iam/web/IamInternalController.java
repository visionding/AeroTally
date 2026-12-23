package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.IamInternalApi;
import com.aerotally.iam.generated.model.QuotaConsumeRequest;
import com.aerotally.iam.generated.model.QuotaConsumeResult;
import com.aerotally.iam.generated.model.QuotaReleaseRequest;
import com.aerotally.iam.generated.model.QuotaReleaseResult;
import com.aerotally.iam.service.QuotaService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class IamInternalController implements IamInternalApi {

    private final QuotaService quotaService;

    public IamInternalController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    @Override
    public ResponseEntity<QuotaConsumeResult> tryConsumeQuota(QuotaConsumeRequest request) {
        requireSameTenant(request == null ? null : request.getTenantId());
        QuotaConsumeResult body = new QuotaConsumeResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(quotaService.tryConsume(request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<QuotaReleaseResult> releaseQuota(QuotaReleaseRequest request) {
        requireSameTenant(request == null ? null : request.getTenantId());
        QuotaReleaseResult body = new QuotaReleaseResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(quotaService.release(request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private void requireSameTenant(String tenantPublicId) {
        if (tenantPublicId == null) {
            return;
        }
        AuthUser user = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        if (user.platformAdmin()) {
            return;
        }
        long requestedTenantId;
        try {
            requestedTenantId = PublicId.decode("tn", tenantPublicId);
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (user.tenantId() == null || user.tenantId() != requestedTenantId) {
            throw new ApiException(ErrorCode.FORBIDDEN, "无权操作该租户配额");
        }
    }
}
