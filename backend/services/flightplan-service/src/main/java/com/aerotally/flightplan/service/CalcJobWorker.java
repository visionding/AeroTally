package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.flightplan.domain.entity.CalcFailureEntity;
import com.aerotally.flightplan.domain.entity.CalcJobEntity;
import com.aerotally.flightplan.domain.mapper.CalcFailureMapper;
import com.aerotally.flightplan.domain.mapper.CalcJobMapper;
import com.aerotally.flightplan.generated.model.FlightPlanDetail;
import com.aerotally.flightplan.generated.model.FlightPlanInput;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Executes one queued calculation job. Idempotent per job: only the consumer that wins the QUEUED -> RUNNING
 * transition runs the calculation.
 */
@Component
public class CalcJobWorker {

    private static final Logger log = LoggerFactory.getLogger(CalcJobWorker.class);
    private static final String ID_PREFIX = CalcJobService.ID_PREFIX;
    private static final String PLAN_ID_PREFIX = "fp";

    private final CalcJobMapper calcJobMapper;
    private final CalcFailureMapper calcFailureMapper;
    private final FlightPlanService flightPlanService;
    private final ObjectMapper objectMapper;

    public CalcJobWorker(CalcJobMapper calcJobMapper, CalcFailureMapper calcFailureMapper,
                         FlightPlanService flightPlanService, ObjectMapper objectMapper) {
        this.calcJobMapper = calcJobMapper;
        this.calcFailureMapper = calcFailureMapper;
        this.flightPlanService = flightPlanService;
        this.objectMapper = objectMapper;
    }

    public void handleMessage(String payload) {
        String jobId = extractJobId(payload);
        if (jobId == null || !jobId.matches("^cj_[1-9][0-9]*$")) {
            log.warn("Ignoring calc-requested message without valid jobId");
            return;
        }
        execute(jobId);
    }

    public void execute(String jobId) {
        long id;
        try {
            id = PublicId.decode(ID_PREFIX, jobId);
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring calc job with invalid id={}", jobId);
            return;
        }
        CalcJobEntity job = calcJobMapper.selectById(id);
        if (job == null) {
            log.warn("Calc job not found id={}", jobId);
            return;
        }
        Instant startedAt = Instant.now();
        if (calcJobMapper.claim(id, startedAt) != 1) {
            log.debug("Calc job id={} already claimed or finished", jobId);
            return;
        }
        long startedNanos = System.nanoTime();
        try {
            FlightPlanInput input = objectMapper.readValue(job.getRequestJson(), FlightPlanInput.class);
            FlightPlanDetail plan = flightPlanService.createAsyncPlan(job.getTenantId(), job.getRequestedBy(), input);
            long planId = PublicId.decode(PLAN_ID_PREFIX, plan.getId());
            calcJobMapper.markSucceeded(id, planId, plan.getId(), Instant.now(), elapsedMs(startedNanos));
        } catch (ApiException ex) {
            String message = truncate(ex.getMessage());
            calcJobMapper.markFailed(id, ex.errorCode().code(), message, Instant.now(), elapsedMs(startedNanos));
            recordFailure(job, ex.errorCode().code(), message);
        } catch (Exception ex) {
            log.warn("Calc job id={} failed unexpectedly: {}", jobId, ex.getClass().getSimpleName());
            calcJobMapper.markFailed(id, ErrorCode.INTERNAL_ERROR.code(), "服务内部错误",
                    Instant.now(), elapsedMs(startedNanos));
            recordFailure(job, ErrorCode.INTERNAL_ERROR.code(), "服务内部错误");
        }
    }

    /**
     * Async job failures are recorded once here (not in the shared prepare path) so monitoring
     * sees quota, persistence and unexpected failures alongside synchronous calculation failures.
     */
    private void recordFailure(CalcJobEntity job, String errorCode, String message) {
        try {
            CalcFailureEntity failure = new CalcFailureEntity();
            failure.setTenantId(job.getTenantId());
            failure.setErrorCode(errorCode);
            failure.setMessage(message);
            failure.setOccurredAt(Instant.now());
            calcFailureMapper.insert(failure);
        } catch (RuntimeException ex) {
            log.warn("Failed to record calc failure for job id={}: {}", job.getPublicId(),
                    ex.getClass().getSimpleName());
        }
    }

    private String extractJobId(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode data = root.path("data");
            JsonNode jobId = data.hasNonNull("jobId") ? data.get("jobId") : root.get("jobId");
            return jobId == null || !jobId.isTextual() ? null : jobId.asText();
        } catch (Exception ex) {
            return null;
        }
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static String truncate(String message) {
        String value = message == null || message.isBlank() ? "计算失败" : message;
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
