package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.ApiKeysApi;
import com.aerotally.iam.generated.model.ApiKeyListResult;
import com.aerotally.iam.generated.model.CreateApiKeyRequest;
import com.aerotally.iam.generated.model.CreateApiKeyResult;
import com.aerotally.iam.generated.model.MessageResult;
import com.aerotally.iam.service.ApiKeyService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApiKeyController implements ApiKeysApi {

    private final ApiKeyService apiKeyService;

    public ApiKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<ApiKeyListResult> listApiKeys() {
        ApiKeyListResult body = new ApiKeyListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(apiKeyService.list(currentUser()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<CreateApiKeyResult> createApiKey(CreateApiKeyRequest createApiKeyRequest) {
        CreateApiKeyResult body = new CreateApiKeyResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(apiKeyService.create(currentUser(), createApiKeyRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('developer:manage')")
    public ResponseEntity<MessageResult> revokeApiKey(String id) {
        MessageResult body = new MessageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(apiKeyService.revoke(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
