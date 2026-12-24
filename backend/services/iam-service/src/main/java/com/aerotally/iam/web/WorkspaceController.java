package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.WorkspaceApi;
import com.aerotally.iam.generated.model.WorkspaceSummaryResult;
import com.aerotally.iam.service.WorkspaceSummaryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WorkspaceController implements WorkspaceApi {

    private final WorkspaceSummaryService workspaceSummaryService;

    public WorkspaceController(WorkspaceSummaryService workspaceSummaryService) {
        this.workspaceSummaryService = workspaceSummaryService;
    }

    @Override
    public ResponseEntity<WorkspaceSummaryResult> getWorkspaceSummary() {
        AuthUser user = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        WorkspaceSummaryResult body = new WorkspaceSummaryResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(workspaceSummaryService.getSummary(user));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
