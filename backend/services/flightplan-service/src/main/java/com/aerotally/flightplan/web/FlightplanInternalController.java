package com.aerotally.flightplan.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.flightplan.generated.api.FlightplanInternalApi;
import com.aerotally.flightplan.generated.model.TenantPlanStatsResult;
import com.aerotally.flightplan.service.TenantPlanStatsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FlightplanInternalController implements FlightplanInternalApi {

    private final TenantPlanStatsService statsService;

    public FlightplanInternalController(TenantPlanStatsService statsService) {
        this.statsService = statsService;
    }

    @Override
    public ResponseEntity<TenantPlanStatsResult> getTenantPlanStats(String tenantId) {
        AuthUser actor = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        TenantPlanStatsResult body = new TenantPlanStatsResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(statsService.getStats(actor, tenantId));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
