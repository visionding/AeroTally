package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AirwaysApi;
import com.aerotally.navdata.generated.model.AirwayDetailResult;
import com.aerotally.navdata.generated.model.AirwayPageResult;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AirwayController implements AirwaysApi {

    private final NavdataQueryService queryService;

    public AirwayController(NavdataQueryService queryService) {
        this.queryService = queryService;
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
}
