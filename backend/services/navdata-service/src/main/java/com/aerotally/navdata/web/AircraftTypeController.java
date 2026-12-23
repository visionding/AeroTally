package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AircraftTypesApi;
import com.aerotally.navdata.generated.model.AircraftTypeListResult;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AircraftTypeController implements AircraftTypesApi {

    private final NavdataQueryService queryService;

    public AircraftTypeController(NavdataQueryService queryService) {
        this.queryService = queryService;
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
}
