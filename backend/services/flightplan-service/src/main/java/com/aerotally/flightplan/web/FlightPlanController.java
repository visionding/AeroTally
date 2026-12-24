package com.aerotally.flightplan.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.flightplan.generated.api.FlightPlansApi;
import com.aerotally.flightplan.generated.model.CalculateFlightPlanRequest;
import com.aerotally.flightplan.generated.model.CompareRequest;
import com.aerotally.flightplan.generated.model.FlightPlanCompareResult;
import com.aerotally.flightplan.generated.model.BatchCalcJobResult;
import com.aerotally.flightplan.generated.model.BatchCreateFlightPlanRequest;
import com.aerotally.flightplan.generated.model.CalculatePreviewResult;
import com.aerotally.flightplan.generated.model.CreateFlightPlanRequest;
import com.aerotally.flightplan.generated.model.FlightPlanDetailResult;
import com.aerotally.flightplan.generated.model.FlightPlanPageResult;
import com.aerotally.flightplan.generated.model.MessageResult;
import com.aerotally.flightplan.generated.model.PlanVersionDetailResult;
import com.aerotally.flightplan.generated.model.PlanVersionListResult;
import com.aerotally.flightplan.generated.model.UpdateFlightPlanRequest;
import com.aerotally.flightplan.service.CalcJobService;
import com.aerotally.flightplan.service.FlightPlanCompareService;
import com.aerotally.flightplan.service.FlightPlanService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
public class FlightPlanController implements FlightPlansApi {

    private final FlightPlanService service;
    private final FlightPlanCompareService compareService;
    private final CalcJobService calcJobService;

    public FlightPlanController(FlightPlanService service, FlightPlanCompareService compareService,
                                CalcJobService calcJobService) {
        this.service = service;
        this.compareService = compareService;
        this.calcJobService = calcJobService;
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:create')")
    public ResponseEntity<CalculatePreviewResult> calculateFlightPlanPreview(CalculateFlightPlanRequest request,
                                                                             String idempotencyKey) {
        CalculatePreviewResult body = new CalculatePreviewResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.preview(request.getInput()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:create')")
    public ResponseEntity<FlightPlanDetailResult> createFlightPlan(CreateFlightPlanRequest request,
                                                                   String idempotencyKey) {
        return detail(service.create(request, idempotencyKey));
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:create')")
    public ResponseEntity<BatchCalcJobResult> createFlightPlanBatch(BatchCreateFlightPlanRequest request) {
        BatchCalcJobResult body = new BatchCalcJobResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(calcJobService.createBatch(request == null ? null : request.getItems()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:read')")
    public ResponseEntity<FlightPlanCompareResult> compareFlightPlans(CompareRequest request) {
        FlightPlanCompareResult body = new FlightPlanCompareResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(compareService.compare(request));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:read')")
    public ResponseEntity<FlightPlanDetailResult> getFlightPlan(String id) {
        return detail(service.get(id));
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:read')")
    public ResponseEntity<FlightPlanPageResult> listFlightPlans(String q, String status, LocalDate from,
                                                                LocalDate to, String sort, Integer page, Integer size) {
        FlightPlanPageResult body = new FlightPlanPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.list(q, status, from, to, sort, page, size));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:update')")
    public ResponseEntity<FlightPlanDetailResult> updateFlightPlan(String id, UpdateFlightPlanRequest request) {
        return detail(service.updateDraft(id, request.getInput()));
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:delete')")
    public ResponseEntity<MessageResult> deleteFlightPlan(String id) {
        MessageResult body = new MessageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.delete(id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:update')")
    public ResponseEntity<FlightPlanDetailResult> recalculateFlightPlan(String id, String idempotencyKey) {
        return detail(service.recalculate(id, idempotencyKey));
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:read')")
    public ResponseEntity<PlanVersionListResult> listFlightPlanVersions(String id) {
        PlanVersionListResult body = new PlanVersionListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.versions(id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:read')")
    public ResponseEntity<PlanVersionDetailResult> getFlightPlanVersion(String id, Integer version) {
        PlanVersionDetailResult body = new PlanVersionDetailResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(service.version(id, version));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('flightplan:export')")
    public ResponseEntity<Resource> getFlightPlanOfp(String id, String format, Integer version) {
        return service.ofp(id, format, version);
    }

    private ResponseEntity<FlightPlanDetailResult> detail(com.aerotally.flightplan.generated.model.FlightPlanDetail detail) {
        FlightPlanDetailResult body = new FlightPlanDetailResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(detail);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
