package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.common.security.tenant.TenantContext;
import com.aerotally.flightplan.domain.entity.CalcJobEntity;
import com.aerotally.flightplan.domain.mapper.CalcJobMapper;
import com.aerotally.flightplan.generated.model.BatchCalcJob;
import com.aerotally.flightplan.generated.model.CalcJob;
import com.aerotally.flightplan.generated.model.FlightPlanInput;
import com.aerotally.flightplan.outbox.OutboxService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Creates and queries async batch calculation jobs. Job execution is performed by {@code CalcJobWorker}.
 */
@Service
public class CalcJobService {

    public static final String ID_PREFIX = "cj";
    private static final int MAX_BATCH_ITEMS = 20;

    private final CalcJobMapper calcJobMapper;
    private final CalculationService calculationService;
    private final OutboxService outboxService;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public CalcJobService(CalcJobMapper calcJobMapper,
                          CalculationService calculationService,
                          OutboxService outboxService,
                          TransactionTemplate transactionTemplate,
                          ObjectMapper objectMapper) {
        this.calcJobMapper = calcJobMapper;
        this.calculationService = calculationService;
        this.outboxService = outboxService;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
    }

    private record Actor(long tenantId, long userId) {
    }

    public BatchCalcJob createBatch(List<FlightPlanInput> items) {
        Actor actor = requireActor();
        if (items == null || items.isEmpty()) {
            throw validation("items", "批量任务至少包含 1 项");
        }
        if (items.size() > MAX_BATCH_ITEMS) {
            throw validation("items", "批量任务最多 " + MAX_BATCH_ITEMS + " 项");
        }
        List<FlightPlanInput> normalized = new ArrayList<>();
        List<FieldIssue> issues = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            try {
                normalized.add(calculationService.normalizeAndValidateDraftInput(items.get(i), actor.tenantId()));
            } catch (ApiException ex) {
                if (ex.details().isEmpty()) {
                    issues.add(new FieldIssue("items[" + i + "]", ex.getMessage()));
                } else {
                    for (FieldIssue detail : ex.details()) {
                        issues.add(new FieldIssue("items[" + i + "]." + detail.field(), detail.message()));
                    }
                }
            }
        }
        if (!issues.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败", issues);
        }
        List<String> jobIds = transactionTemplate.execute(status -> {
            List<String> created = new ArrayList<>();
            for (FlightPlanInput input : normalized) {
                Instant now = Instant.now();
                CalcJobEntity job = new CalcJobEntity();
                job.setPublicId("tmp-" + UUID.randomUUID().toString().substring(0, 30));
                job.setTenantId(actor.tenantId());
                job.setStatus("QUEUED");
                job.setRequestJson(writeJson(input));
                job.setRequestedBy(actor.userId());
                job.setCreatedAt(now);
                calcJobMapper.insert(job);
                String publicId = PublicId.encode(ID_PREFIX, job.getId());
                job.setPublicId(publicId);
                calcJobMapper.updateById(job);
                outboxService.enqueueCalcRequested(actor.tenantId(), actor.userId(), publicId);
                created.add(publicId);
            }
            return created;
        });
        return new BatchCalcJob().jobIds(jobIds == null ? List.of() : jobIds);
    }

    public CalcJob get(String jobId) {
        Actor actor = requireActor();
        if (jobId == null || !jobId.matches("^cj_[1-9][0-9]*$")) {
            throw validation("jobId", "计算任务标识格式无效");
        }
        long id;
        try {
            id = PublicId.decode(ID_PREFIX, jobId);
        } catch (IllegalArgumentException ex) {
            throw validation("jobId", "计算任务标识格式无效");
        }
        CalcJobEntity job = calcJobMapper.selectOne(new QueryWrapper<CalcJobEntity>()
                .eq("id", id)
                .eq("tenant_id", actor.tenantId()));
        if (job == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "计算任务不存在或无权访问");
        }
        CalcJob view = new CalcJob();
        view.setId(job.getPublicId());
        view.setStatus(CalcJob.StatusEnum.fromValue(job.getStatus()));
        view.setPlanId(job.getPlanPublicId());
        view.setErrorCode(job.getErrorCode());
        view.setErrorMessage(job.getErrorMessage());
        view.setCreatedAt(toUtc(job.getCreatedAt()));
        view.setStartedAt(toUtc(job.getStartedAt()));
        view.setFinishedAt(toUtc(job.getFinishedAt()));
        return view;
    }

    public String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to serialize calc job payload", ex);
        }
    }

    private static OffsetDateTime toUtc(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Actor requireActor() {
        TenantContext.Context tenant = TenantContext.current();
        if (tenant == null || tenant.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "请先选择租户");
        }
        AuthUser user = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        return new Actor(tenant.tenantId(), user.userId());
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
