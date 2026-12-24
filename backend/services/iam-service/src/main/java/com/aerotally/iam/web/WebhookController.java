package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.WebhooksApi;
import com.aerotally.iam.generated.model.CreateWebhookRequest;
import com.aerotally.iam.generated.model.CreateWebhookResult;
import com.aerotally.iam.generated.model.MessageResult;
import com.aerotally.iam.generated.model.UpdateWebhookRequest;
import com.aerotally.iam.generated.model.WebhookListResult;
import com.aerotally.iam.generated.model.WebhookResult;
import com.aerotally.iam.generated.model.WebhookTestResult;
import com.aerotally.iam.service.WebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WebhookController implements WebhooksApi {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<WebhookListResult> listWebhooks() {
        WebhookListResult body = new WebhookListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(webhookService.list(currentUser()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<CreateWebhookResult> createWebhook(CreateWebhookRequest createWebhookRequest) {
        CreateWebhookResult body = new CreateWebhookResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(webhookService.create(currentUser(), createWebhookRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<WebhookResult> updateWebhook(String id, UpdateWebhookRequest updateWebhookRequest) {
        WebhookResult body = new WebhookResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(webhookService.update(currentUser(), id, updateWebhookRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<MessageResult> deleteWebhook(String id) {
        MessageResult body = new MessageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(webhookService.delete(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<WebhookTestResult> testWebhook(String id) {
        WebhookTestResult body = new WebhookTestResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(webhookService.test(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
