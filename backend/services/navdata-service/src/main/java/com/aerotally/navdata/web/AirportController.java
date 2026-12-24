package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AirportsApi;
import com.aerotally.navdata.generated.model.AirportPageResult;
import com.aerotally.navdata.generated.model.AirportResult;
import com.aerotally.navdata.generated.model.AirportUpsertRequest;
import com.aerotally.navdata.service.NavdataAdminService;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AirportController implements AirportsApi {

    private final NavdataQueryService queryService;
    private final NavdataAdminService adminService;

    public AirportController(NavdataQueryService queryService, NavdataAdminService adminService) {
        this.queryService = queryService;
        this.adminService = adminService;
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

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AirportResult> createAirport(AirportUpsertRequest airportUpsertRequest) {
        AirportResult body = new AirportResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.createAirport(airportUpsertRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AirportResult> updateAirport(String icao, AirportUpsertRequest airportUpsertRequest) {
        AirportResult body = new AirportResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(adminService.updateAirport(icao, airportUpsertRequest));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
