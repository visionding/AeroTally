package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.iam.generated.api.TeamApi;
import com.aerotally.iam.generated.model.AddTeamMemberRequest;
import com.aerotally.iam.generated.model.AddTeamMemberResult;
import com.aerotally.iam.generated.model.TeamMemberListResult;
import com.aerotally.iam.generated.model.TeamMemberResult;
import com.aerotally.iam.generated.model.UpdateTeamMemberRequest;
import com.aerotally.iam.service.TeamService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TeamController implements TeamApi {

    private final TeamService teamService;

    public TeamController(TeamService teamService) {
        this.teamService = teamService;
    }

    @Override
    @PreAuthorize("hasAuthority('team:read')")
    public ResponseEntity<TeamMemberListResult> listTeamMembers() {
        TeamMemberListResult body = new TeamMemberListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(teamService.listMembers(currentUser()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('team:manage')")
    public ResponseEntity<AddTeamMemberResult> addTeamMember(AddTeamMemberRequest addTeamMemberRequest) {
        AddTeamMemberResult body = new AddTeamMemberResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(teamService.addMember(currentUser(), addTeamMemberRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('team:manage')")
    public ResponseEntity<TeamMemberResult> updateTeamMember(String id, UpdateTeamMemberRequest updateTeamMemberRequest) {
        TeamMemberResult body = new TeamMemberResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(teamService.updateMember(currentUser(), id, updateTeamMemberRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static AuthUser currentUser() {
        return SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
    }
}
