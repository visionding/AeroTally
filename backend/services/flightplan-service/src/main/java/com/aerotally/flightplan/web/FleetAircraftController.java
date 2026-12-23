package com.aerotally.flightplan.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.flightplan.generated.api.FleetApi;
import com.aerotally.flightplan.generated.model.CreateFleetAircraftRequest;
import com.aerotally.flightplan.generated.model.FleetAircraft;
import com.aerotally.flightplan.generated.model.FleetAircraftListResult;
import com.aerotally.flightplan.generated.model.FleetAircraftResult;
import com.aerotally.flightplan.generated.model.MessageResponse;
import com.aerotally.flightplan.generated.model.MessageResult;
import com.aerotally.flightplan.generated.model.UpdateFleetAircraftRequest;
import com.aerotally.flightplan.service.FleetAircraftService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FleetAircraftController implements FleetApi {

    private final FleetAircraftService service;

    public FleetAircraftController(FleetAircraftService service) {
        this.service = service;
    }

    @Override
    @PreAuthorize("hasAuthority('fleet:read')")
    public ResponseEntity<FleetAircraftListResult> listFleetAircraft(String aircraftTypeId, String status) {
        FleetAircraftListResult body = new FleetAircraftListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.list(aircraftTypeId, status));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('fleet:write')")
    public ResponseEntity<FleetAircraftResult> createFleetAircraft(CreateFleetAircraftRequest createFleetAircraftRequest) {
        return single(service.create(createFleetAircraftRequest));
    }

    @Override
    @PreAuthorize("hasAuthority('fleet:write')")
    public ResponseEntity<FleetAircraftResult> updateFleetAircraft(String id, UpdateFleetAircraftRequest updateFleetAircraftRequest) {
        return single(service.update(id, updateFleetAircraftRequest));
    }

    @Override
    @PreAuthorize("hasAuthority('fleet:write')")
    public ResponseEntity<MessageResult> deleteFleetAircraft(String id) {
        MessageResponse response = service.delete(id);
        MessageResult body = new MessageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(response);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private ResponseEntity<FleetAircraftResult> single(FleetAircraft aircraft) {
        FleetAircraftResult body = new FleetAircraftResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(aircraft);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
