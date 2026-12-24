package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.FuelPoliciesApi;
import com.aerotally.navdata.generated.model.FuelPolicyListResult;
import com.aerotally.navdata.generated.model.FuelPolicyResult;
import com.aerotally.navdata.generated.model.FuelPolicyUpsertRequest;
import com.aerotally.navdata.service.NavdataAdminService;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FuelPolicyController implements FuelPoliciesApi {

    private final NavdataQueryService queryService;
    private final NavdataAdminService adminService;

    public FuelPolicyController(NavdataQueryService queryService, NavdataAdminService adminService) {
        this.queryService = queryService;
        this.adminService = adminService;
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

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<FuelPolicyResult> createFuelPolicy(FuelPolicyUpsertRequest request) {
        FuelPolicyResult body = new FuelPolicyResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.createFuelPolicy(request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<FuelPolicyResult> updateFuelPolicy(String id, FuelPolicyUpsertRequest request) {
        FuelPolicyResult body = new FuelPolicyResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.updateFuelPolicy(id, request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
