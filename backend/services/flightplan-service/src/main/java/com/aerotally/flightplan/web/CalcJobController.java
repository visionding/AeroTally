package com.aerotally.flightplan.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.flightplan.generated.api.CalcJobsApi;
import com.aerotally.flightplan.generated.model.CalcJobResult;
import com.aerotally.flightplan.service.CalcJobService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CalcJobController implements CalcJobsApi {

    private final CalcJobService service;

    public CalcJobController(CalcJobService service) {
        this.service = service;
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:read')")
    public ResponseEntity<CalcJobResult> getCalcJob(String jobId) {
        CalcJobResult body = new CalcJobResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.get(jobId));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
