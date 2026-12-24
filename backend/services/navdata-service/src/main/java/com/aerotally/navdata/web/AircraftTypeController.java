package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AircraftTypesApi;
import com.aerotally.navdata.generated.model.AircraftTypeListResult;
import com.aerotally.navdata.generated.model.AircraftTypeResult;
import com.aerotally.navdata.generated.model.AircraftTypeUpsertRequest;
import com.aerotally.navdata.service.NavdataAdminService;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AircraftTypeController implements AircraftTypesApi {

    private final NavdataQueryService queryService;
    private final NavdataAdminService adminService;

    public AircraftTypeController(NavdataQueryService queryService, NavdataAdminService adminService) {
        this.queryService = queryService;
        this.adminService = adminService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<AircraftTypeListResult> listAircraftTypes() {
        AircraftTypeListResult body = new AircraftTypeListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.listAircraftTypes());
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AircraftTypeResult> createAircraftType(AircraftTypeUpsertRequest request) {
        AircraftTypeResult body = new AircraftTypeResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.createAircraftType(request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AircraftTypeResult> updateAircraftType(String id, AircraftTypeUpsertRequest request) {
        AircraftTypeResult body = new AircraftTypeResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.updateAircraftType(id, request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
