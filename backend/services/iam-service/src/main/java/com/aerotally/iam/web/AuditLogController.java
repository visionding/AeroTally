package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.AuditApi;
import com.aerotally.iam.generated.model.AuditLogPageResult;
import com.aerotally.iam.generated.model.AuditLogResult;
import com.aerotally.iam.generated.model.AuditLogSearchRequest;
import com.aerotally.iam.service.AuditLogService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

@RestController
public class AuditLogController implements AuditApi {

    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final AuditLogService auditLogService;

    public AuditLogController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Override
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<AuditLogPageResult> searchAuditLogs(AuditLogSearchRequest auditLogSearchRequest) {
        return ResponseEntity.ok(auditLogService.search(currentUser(), auditLogSearchRequest));
    }

    @Override
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<AuditLogResult> getAuditLog(String id) {
        return ResponseEntity.ok(auditLogService.get(currentUser(), id));
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }

    @Override
    @PreAuthorize("hasAuthority('audit:read')")
    public ResponseEntity<Resource> exportAuditLogs(AuditLogSearchRequest auditLogSearchRequest) {
        AuditLogService.ExportFile file = auditLogService.exportCsv(currentUser(), auditLogSearchRequest);
        ByteArrayResource body = new ByteArrayResource(file.content());
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .contentLength(file.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(body);
    }
}
