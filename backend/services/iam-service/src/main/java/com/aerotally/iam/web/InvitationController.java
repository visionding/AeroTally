package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.InvitationsApi;
import com.aerotally.iam.generated.model.AcceptInvitationRequest;
import com.aerotally.iam.generated.model.AcceptInvitationResult;
import com.aerotally.iam.generated.model.CreateTeamInvitationRequest;
import com.aerotally.iam.generated.model.CreateTeamInvitationResult;
import com.aerotally.iam.generated.model.TeamInvitationListResult;
import com.aerotally.iam.generated.model.TeamInvitationResult;
import com.aerotally.iam.service.InvitationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InvitationController implements InvitationsApi {

    private final InvitationService invitationService;

    public InvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @Override
    @PreAuthorize("hasAuthority('team:read')")
    public ResponseEntity<TeamInvitationListResult> listTeamInvitations() {
        TeamInvitationListResult body = new TeamInvitationListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(invitationService.list(currentUser()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('team:manage')")
    public ResponseEntity<CreateTeamInvitationResult> createTeamInvitation(
            CreateTeamInvitationRequest createTeamInvitationRequest) {
        CreateTeamInvitationResult body = new CreateTeamInvitationResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(invitationService.create(currentUser(), createTeamInvitationRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('team:manage')")
    public ResponseEntity<TeamInvitationResult> revokeTeamInvitation(String id) {
        TeamInvitationResult body = new TeamInvitationResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(invitationService.revoke(currentUser(), id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<AcceptInvitationResult> acceptInvitation(
            AcceptInvitationRequest acceptInvitationRequest) {
        AcceptInvitationResult body = new AcceptInvitationResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(invitationService.accept(acceptInvitationRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
