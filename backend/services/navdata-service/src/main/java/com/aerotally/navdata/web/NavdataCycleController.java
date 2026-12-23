package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.NavdataApi;
import com.aerotally.navdata.generated.model.NavdataCycleResult;
import com.aerotally.navdata.service.NavdataQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NavdataCycleController implements NavdataApi {

    private final NavdataQueryService queryService;

    public NavdataCycleController(NavdataQueryService queryService) {
        this.queryService = queryService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<NavdataCycleResult> getNavdataCycle() {
        NavdataCycleResult body = new NavdataCycleResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(queryService.getActiveCycle());
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
