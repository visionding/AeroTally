package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AirwaysApi;
import com.aerotally.navdata.generated.model.AirwayDetailResult;
import com.aerotally.navdata.generated.model.AirwayPageResult;
import com.aerotally.navdata.generated.model.AirwayUpsertRequest;
import com.aerotally.navdata.service.NavdataAdminService;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AirwayController implements AirwaysApi {

    private final NavdataQueryService queryService;
    private final NavdataAdminService adminService;

    public AirwayController(NavdataQueryService queryService, NavdataAdminService adminService) {
        this.queryService = queryService;
        this.adminService = adminService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<AirwayPageResult> listAirways(String q, Integer page, Integer size) {
        AirwayPageResult body = new AirwayPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.listAirways(q, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<AirwayDetailResult> getAirway(String id) {
        AirwayDetailResult body = new AirwayDetailResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.getAirway(id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AirwayDetailResult> createAirway(AirwayUpsertRequest airwayUpsertRequest) {
        AirwayDetailResult body = new AirwayDetailResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.createAirway(airwayUpsertRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AirwayDetailResult> updateAirway(String id, AirwayUpsertRequest airwayUpsertRequest) {
        AirwayDetailResult body = new AirwayDetailResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.updateAirway(id, airwayUpsertRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
