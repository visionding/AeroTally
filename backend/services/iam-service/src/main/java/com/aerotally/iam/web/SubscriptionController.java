package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.SubscriptionApi;
import com.aerotally.iam.generated.model.SubscriptionResult;
import com.aerotally.iam.generated.model.SubscriptionUsageResult;
import com.aerotally.iam.service.SubscriptionService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
public class SubscriptionController implements SubscriptionApi {

    private final SubscriptionService subscriptionService;

    public SubscriptionController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @Override
    @PreAuthorize("hasAuthority('subscription:read')")
    public ResponseEntity<SubscriptionResult> getSubscription() {
        SubscriptionResult body = new SubscriptionResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(subscriptionService.getSubscription(currentUser()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('subscription:read')")
    public ResponseEntity<SubscriptionUsageResult> listSubscriptionUsage(LocalDate from, LocalDate to,
                                                                         Integer page, Integer size) {
        SubscriptionUsageResult body = new SubscriptionUsageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(subscriptionService.listUsage(currentUser(), from, to, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
