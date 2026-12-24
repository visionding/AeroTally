package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.WaypointsApi;
import com.aerotally.navdata.generated.model.WaypointPageResult;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WaypointController implements WaypointsApi {

    private final NavdataQueryService queryService;

    public WaypointController(NavdataQueryService queryService) {
        this.queryService = queryService;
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
}
