package com.aerotally.flightplan.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.flightplan.generated.api.FlightplanInternalApi;
import com.aerotally.flightplan.generated.model.OpsCalcStatsResult;
import com.aerotally.flightplan.generated.model.TenantPlanStatsResult;
import com.aerotally.flightplan.service.OpsCalcStatsService;
import com.aerotally.flightplan.service.TenantPlanStatsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

@RestController
public class FlightplanInternalController implements FlightplanInternalApi {

    private final TenantPlanStatsService statsService;
    private final OpsCalcStatsService opsCalcStatsService;

    public FlightplanInternalController(TenantPlanStatsService statsService,
                                        OpsCalcStatsService opsCalcStatsService) {
        this.statsService = statsService;
        this.opsCalcStatsService = opsCalcStatsService;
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

    @Override
    public ResponseEntity<OpsCalcStatsResult> getOpsCalcStats(OffsetDateTime from, OffsetDateTime to) {
        OpsCalcStatsResult body = new OpsCalcStatsResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(opsCalcStatsService.getStats(from, to));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
