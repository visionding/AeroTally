package com.aerotally.iam.web;

import com.aerotally.iam.generated.api.MonitorApi;
import com.aerotally.iam.generated.model.MonitorApiUsageResult;
import com.aerotally.iam.generated.model.MonitorCalcTasksResult;
import com.aerotally.iam.generated.model.MonitorJobsResult;
import com.aerotally.iam.generated.model.MonitorOverviewResult;
import com.aerotally.iam.generated.model.MonitorServicesResult;
import com.aerotally.iam.service.MonitorService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

@RestController
@PreAuthorize("hasAuthority('monitor:read')")
public class MonitorController implements MonitorApi {

    private final MonitorService monitorService;

    public MonitorController(MonitorService monitorService) {
        this.monitorService = monitorService;
    }

    @Override
    public ResponseEntity<MonitorOverviewResult> getMonitorOverview() {
        return ResponseEntity.ok(monitorService.overview());
    }

    @Override
    public ResponseEntity<MonitorServicesResult> listMonitorServices() {
        return ResponseEntity.ok(monitorService.services());
    }

    @Override
    public ResponseEntity<MonitorJobsResult> listMonitorJobs(Integer limit) {
        return ResponseEntity.ok(monitorService.jobs(limit));
    }

    @Override
    public ResponseEntity<MonitorCalcTasksResult> getMonitorCalcTasks(OffsetDateTime from, OffsetDateTime to) {
        return ResponseEntity.ok(monitorService.calcTasks(from, to));
    }

    @Override
    public ResponseEntity<MonitorApiUsageResult> getMonitorApiUsage(OffsetDateTime from, OffsetDateTime to,
                                                                    String groupBy) {
        return ResponseEntity.ok(monitorService.apiUsage(from, to, groupBy));
    }
}
