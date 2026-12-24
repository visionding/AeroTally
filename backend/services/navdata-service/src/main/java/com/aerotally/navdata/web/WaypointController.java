package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.WaypointsApi;
import com.aerotally.navdata.generated.model.WaypointPageResult;
import com.aerotally.navdata.generated.model.WaypointResult;
import com.aerotally.navdata.generated.model.WaypointUpsertRequest;
import com.aerotally.navdata.service.NavdataAdminService;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WaypointController implements WaypointsApi {

    private final NavdataQueryService queryService;
    private final NavdataAdminService adminService;

    public WaypointController(NavdataQueryService queryService, NavdataAdminService adminService) {
        this.queryService = queryService;
        this.adminService = adminService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<WaypointPageResult> listWaypoints(String q, Integer page, Integer size) {
        WaypointPageResult body = new WaypointPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.listWaypoints(q, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<WaypointResult> createWaypoint(WaypointUpsertRequest waypointUpsertRequest) {
        WaypointResult body = new WaypointResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.createWaypoint(waypointUpsertRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<WaypointResult> updateWaypoint(String ident, WaypointUpsertRequest waypointUpsertRequest) {
        WaypointResult body = new WaypointResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.updateWaypoint(ident, waypointUpsertRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
