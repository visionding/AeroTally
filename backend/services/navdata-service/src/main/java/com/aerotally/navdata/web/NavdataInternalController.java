package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.NavdataInternalApi;
import com.aerotally.navdata.generated.model.CalcContextRequest;
import com.aerotally.navdata.generated.model.CalcContextResult;
import com.aerotally.navdata.generated.model.OpsCycleResult;
import com.aerotally.navdata.service.NavdataOpsService;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NavdataInternalController implements NavdataInternalApi {

    private final NavdataQueryService queryService;
    private final NavdataOpsService opsService;

    public NavdataInternalController(NavdataQueryService queryService, NavdataOpsService opsService) {
        this.queryService = queryService;
        this.opsService = opsService;
    }

    @Override
    public ResponseEntity<CalcContextResult> getCalcContext(CalcContextRequest calcContextRequest) {
        CalcContextResult body = new CalcContextResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.getCalcContext(calcContextRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<OpsCycleResult> getOpsCycle() {
        OpsCycleResult body = new OpsCycleResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(opsService.getOpsCycle());
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
