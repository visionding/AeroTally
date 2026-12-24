package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.NotificationsApi;
import com.aerotally.iam.generated.model.NotificationListResult;
import com.aerotally.iam.generated.model.NotificationResult;
import com.aerotally.iam.generated.model.ReadAllNotificationsResult;
import com.aerotally.iam.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController implements NotificationsApi {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Override
    public ResponseEntity<NotificationListResult> listNotifications(Boolean unreadOnly,
                                                                    Integer page,
                                                                    Integer size) {
        NotificationListResult body = new NotificationListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(notificationService.list(currentUser(), unreadOnly, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<ReadAllNotificationsResult> readAllNotifications() {
        ReadAllNotificationsResult body = new ReadAllNotificationsResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(notificationService.markAllRead(currentUser()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<NotificationResult> readNotification(String id) {
        NotificationResult body = new NotificationResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(notificationService.markRead(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
