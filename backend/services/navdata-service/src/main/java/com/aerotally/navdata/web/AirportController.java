package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AirportsApi;
import com.aerotally.navdata.generated.model.AirportPageResult;
import com.aerotally.navdata.generated.model.AirportResult;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AirportController implements AirportsApi {

    private final NavdataQueryService queryService;

    public AirportController(NavdataQueryService queryService) {
        this.queryService = queryService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<AirportPageResult> listAirports(String q, Integer page, Integer size) {
        AirportPageResult body = new AirportPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.listAirports(q, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<AirportResult> getAirport(String icao) {
        AirportResult body = new AirportResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.getAirport(icao));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
