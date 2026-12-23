package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.FuelPoliciesApi;
import com.aerotally.navdata.generated.model.FuelPolicyListResult;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FuelPolicyController implements FuelPoliciesApi {

    private final NavdataQueryService queryService;

    public FuelPolicyController(NavdataQueryService queryService) {
        this.queryService = queryService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<FuelPolicyListResult> listFuelPolicies() {
        FuelPolicyListResult body = new FuelPolicyListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.listFuelPolicies());
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
