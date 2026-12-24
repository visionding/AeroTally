package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.messaging.MessagePublisher;
import com.aerotally.common.core.messaging.PublishedMessage;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.common.security.tenant.TenantContext;
import com.aerotally.flightplan.client.QuotaClient;
import com.aerotally.flightplan.domain.entity.CalcFailureEntity;
import com.aerotally.flightplan.domain.entity.FlightPlanEntity;
import com.aerotally.flightplan.domain.entity.FlightPlanSnapshotEntity;
import com.aerotally.flightplan.domain.mapper.CalcFailureMapper;
import com.aerotally.flightplan.domain.mapper.FlightPlanIdempotencyMapper;
import com.aerotally.flightplan.domain.mapper.FlightPlanMapper;
import com.aerotally.flightplan.domain.mapper.FlightPlanSnapshotMapper;
import com.aerotally.flightplan.outbox.OutboxService;
import com.aerotally.flightplan.generated.model.CalculationPreview;
import com.aerotally.flightplan.generated.model.CalculationResultView;
import com.aerotally.flightplan.generated.model.CreateFlightPlanRequest;
import com.aerotally.flightplan.generated.model.FlightPlanDetail;
import com.aerotally.flightplan.generated.model.FlightPlanInput;
import com.aerotally.flightplan.generated.model.FlightPlanListItem;
import com.aerotally.flightplan.generated.model.FlightPlanPage;
import com.aerotally.flightplan.generated.model.MessageResponse;
import com.aerotally.flightplan.generated.model.PlanVersionDetail;
import com.aerotally.flightplan.generated.model.PlanVersionList;
import com.aerotally.flightplan.generated.model.PlanVersionSummary;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

@Service
public class FlightPlanService {

    private static final Logger log = LoggerFactory.getLogger(FlightPlanService.class);

    private static final String ID_PREFIX = "fp";
    private static final String TRIGGER_CREATE = "CREATE";
    private static final String TRIGGER_RECALCULATE = "RECALCULATE";
    private static final int MAX_PAGE = 10000;
    private static final int MAX_PAGE_SIZE = 100;
    private static final DateTimeFormatter PLAN_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
            .withZone(ZoneOffset.UTC);

    private final FlightPlanMapper planMapper;
    private final FlightPlanSnapshotMapper snapshotMapper;
    private final FlightPlanIdempotencyMapper idempotencyMapper;
    private final CalcFailureMapper calcFailureMapper;
    private final CalculationService calculationService;
    private final QuotaClient quotaClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final MessagePublisher messagePublisher;
    private final OutboxService outboxService;
    private final OfpRenderer ofpRenderer = new OfpRenderer();

    public FlightPlanService(FlightPlanMapper planMapper,
                             FlightPlanSnapshotMapper snapshotMapper,
                             FlightPlanIdempotencyMapper idempotencyMapper,
                             CalcFailureMapper calcFailureMapper,
                             CalculationService calculationService,
                             QuotaClient quotaClient,
                             ObjectMapper objectMapper,
                             TransactionTemplate transactionTemplate,
                             MessagePublisher messagePublisher,
                             OutboxService outboxService) {
        this.planMapper = planMapper;
        this.snapshotMapper = snapshotMapper;
        this.idempotencyMapper = idempotencyMapper;
        this.calcFailureMapper = calcFailureMapper;
        this.calculationService = calculationService;
        this.quotaClient = quotaClient;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.messagePublisher = messagePublisher;
        this.outboxService = outboxService;
    }

    private record Actor(long tenantId, long userId) {
    }

    private record TimedPrepared(CalculationService.PreparedCalculation prepared, long durationMs) {
    }

    public CalculationPreview preview(FlightPlanInput input) {
        Actor actor = requireActor();
        TimedPrepared timed = prepareMeasured(input, actor.tenantId(), null, true);
        CalculationService.PreparedCalculation prepared = timed.prepared();
        CalculationPreview preview = new CalculationPreview();
        preview.setInput(prepared.input());
        preview.setResult(prepared.result());
        return preview;
    }

    public FlightPlanDetail create(CreateFlightPlanRequest request, String idempotencyKey) {
        return createForActor(request, idempotencyKey, requireActor(), true);
    }

    /**
     * Creates and calculates a plan on behalf of an explicit actor (used by the async calc-job worker).
     */
    public FlightPlanDetail createAsyncPlan(long tenantId, long userId, FlightPlanInput rawInput) {
        CreateFlightPlanRequest request = new CreateFlightPlanRequest()
                .input(rawInput)
                .draft(false)
                .calculate(true);
        return createForActor(request, null, new Actor(tenantId, userId), false);
    }

    private FlightPlanDetail createForActor(CreateFlightPlanRequest request, String idempotencyKey, Actor actor,
                                            boolean recordFailure) {
        if (request == null || request.getInput() == null) {
            throw validation("input", "计算输入不能为空");
        }
        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestHash = sha256(writeJson(request));
        if (normalizedKey != null) {
            FlightPlanDetail replay = findReplay(actor.tenantId(), TRIGGER_CREATE, normalizedKey, requestHash);
            if (replay != null) {
                return replay;
            }
        }
        boolean draft = Boolean.TRUE.equals(request.getDraft())
                || Boolean.FALSE.equals(request.getCalculate());
        if (draft) {
            FlightPlanInput input = calculationService.normalizeAndValidateDraftInput(request.getInput(), actor.tenantId());
            String inputJson = writeJson(input);
            try {
                return transactionTemplate.execute(status -> {
                    FlightPlanEntity entity = insertPlan(actor, input, inputJson, "DRAFT", 0);
                    FlightPlanDetail detail = toDetail(entity, null);
                    if (normalizedKey != null) {
                        insertIdempotency(actor.tenantId(), TRIGGER_CREATE, normalizedKey, requestHash,
                                entity.getId(), detail);
                    }
                    enqueueAudit(actor, "flightplan.created", detail, null);
                    return detail;
                });
            } catch (DataIntegrityViolationException ex) {
                if (normalizedKey != null) {
                    FlightPlanDetail replay = findReplay(actor.tenantId(), TRIGGER_CREATE, normalizedKey, requestHash);
                    if (replay != null) {
                        return replay;
                    }
                }
                throw ex;
            }
        }
        // Local, cheap validation happens before quota pre-deduction; upstream calls and calculation happen after.
        FlightPlanInput normalizedInput = calculationService.normalizeAndValidateDraftInput(
                request.getInput(), actor.tenantId());
        String quotaKey = UUID.randomUUID().toString();
        quotaClient.consume(actor.tenantId(), quotaKey, TRIGGER_CREATE, requestHash);
        try {
            TimedPrepared timed = prepareMeasured(normalizedInput, actor.tenantId(), null, recordFailure);
            CalculationService.PreparedCalculation prepared = timed.prepared();
            String inputJson = writeJson(prepared.input());
            String resultJson = writeJson(calculationService.withVersion(prepared.result(), 1));
            FlightPlanDetail calculated = transactionTemplate.execute(status -> {
                FlightPlanEntity entity = insertPlan(actor, prepared.input(), inputJson, "CALCULATED", 1);
                insertSnapshot(entity, actor, 1, TRIGGER_CREATE, inputJson, resultJson, prepared.result(),
                        timed.durationMs());
                FlightPlanDetail detail = toDetail(entity, findSnapshot(entity.getId(), 1));
                if (normalizedKey != null) {
                    insertIdempotency(actor.tenantId(), TRIGGER_CREATE, normalizedKey, requestHash,
                            entity.getId(), detail);
                }
                enqueueAudit(actor, "flightplan.calculated", detail, 1);
                return detail;
            });
            publishPlanCalculated(actor.tenantId(), calculated);
            return calculated;
        } catch (RuntimeException ex) {
            releaseQuotaQuietly(actor.tenantId(), quotaKey, TRIGGER_CREATE, requestHash);
            if (normalizedKey != null) {
                FlightPlanDetail replay = findReplay(actor.tenantId(), TRIGGER_CREATE, normalizedKey, requestHash);
                if (replay != null) {
                    return replay;
                }
            }
            throw ex;
        }
    }

    public FlightPlanDetail updateDraft(String publicId, FlightPlanInput rawInput) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        if (!"DRAFT".equals(plan.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "仅草稿状态可编辑");
        }
        FlightPlanInput input = calculationService.normalizeAndValidateDraftInput(rawInput, actor.tenantId());
        String inputJson = writeJson(input);
        int updated = planMapper.updateDraft(plan.getId(), actor.tenantId(), input.getOrigin(), input.getDestination(),
                input.getAircraftType(), input.getRegistration(), input.getEtdUtc().toInstant(), inputJson,
                Instant.now(), plan.getLockVersion());
        if (updated == 0) {
            throw new ApiException(ErrorCode.CONFLICT, "计划已被修改，请刷新后重试");
        }
        FlightPlanEntity refreshed = planMapper.selectById(plan.getId());
        FlightPlanDetail updatedDetail = toDetail(refreshed, null);
        enqueueAudit(actor, "flightplan.updated", updatedDetail, null);
        return updatedDetail;
    }

    public FlightPlanDetail recalculate(String publicId, String idempotencyKey) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestHash = sha256(TRIGGER_RECALCULATE + "|" + plan.getPublicId() + "|" + plan.getInputJson());
        if (normalizedKey != null) {
            FlightPlanDetail replay = findReplay(actor.tenantId(), TRIGGER_RECALCULATE, normalizedKey, requestHash);
            if (replay != null) {
                return replay;
            }
        }
        if ("ARCHIVED".equals(plan.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "已归档计划不可重算");
        }
        FlightPlanInput input = readJson(plan.getInputJson(), FlightPlanInput.class);
        calculationService.normalizeAndValidateDraftInput(input, actor.tenantId());
        int previousVersion = plan.getCurrentVersion() == null ? 0 : plan.getCurrentVersion();
        int nextVersion = previousVersion + 1;
        String quotaKey = UUID.randomUUID().toString();
        quotaClient.consume(actor.tenantId(), quotaKey, TRIGGER_RECALCULATE, requestHash);
        try {
            TimedPrepared timed = prepareMeasured(input, actor.tenantId(), plan.getPlanNo(), true);
            CalculationService.PreparedCalculation prepared = timed.prepared();
            String inputJson = writeJson(prepared.input());
            String resultJson = writeJson(calculationService.withVersion(prepared.result(), nextVersion));
            FlightPlanDetail calculated = transactionTemplate.execute(status -> {
                int promoted = planMapper.promoteCalculated(plan.getId(), actor.tenantId(), nextVersion,
                        previousVersion, Instant.now());
                if (promoted == 0) {
                    throw new ApiException(ErrorCode.CONFLICT, "计划状态已变化，请刷新后重试");
                }
                insertSnapshot(plan, actor, nextVersion, TRIGGER_RECALCULATE, inputJson, resultJson,
                        prepared.result(), timed.durationMs());
                FlightPlanEntity refreshed = planMapper.selectById(plan.getId());
                refreshed.setInputJson(inputJson);
                FlightPlanDetail detail = toDetail(refreshed, findSnapshot(refreshed.getId(), nextVersion));
                if (normalizedKey != null) {
                    insertIdempotency(actor.tenantId(), TRIGGER_RECALCULATE, normalizedKey, requestHash,
                            plan.getId(), detail);
                }
                enqueueAudit(actor, "flightplan.recalculated", detail, nextVersion);
                return detail;
            });
            publishPlanCalculated(actor.tenantId(), calculated);
            return calculated;
        } catch (RuntimeException ex) {
            releaseQuotaQuietly(actor.tenantId(), quotaKey, TRIGGER_RECALCULATE, requestHash);
            if (normalizedKey != null) {
                FlightPlanDetail replay = findReplay(actor.tenantId(), TRIGGER_RECALCULATE, normalizedKey, requestHash);
                if (replay != null) {
                    return replay;
                }
            }
            throw ex;
        }
    }

    public FlightPlanPage list(String q, String status, LocalDate from, LocalDate to,
                               String sort, Integer page, Integer size) {
        Actor actor = requireActor();
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        if (pageNo < 1 || pageNo > MAX_PAGE) {
            throw validation("page", "page 必须在 1.." + MAX_PAGE + " 之间");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw validation("size", "size 必须在 1.." + MAX_PAGE_SIZE + " 之间");
        }
        String statusFilter = status == null ? "ALL" : status.trim().toUpperCase(Locale.ROOT);
        if (!List.of("ALL", "DRAFT", "CALCULATED", "ARCHIVED").contains(statusFilter)) {
            throw validation("status", "状态参数无效");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw validation("from", "开始日期不能晚于结束日期");
        }
        String sortValue = sort == null ? "createdAtDesc" : sort;
        if (!List.of("createdAtDesc", "etdAsc").contains(sortValue)) {
            throw validation("sort", "排序参数无效");
        }
        Long count = planMapper.selectCount(listFilter(actor, statusFilter, q, from, to));
        long total = count == null ? 0 : count;
        long offset = (long) (pageNo - 1) * pageSize;
        List<FlightPlanEntity> rows = List.of();
        if (offset < total) {
            QueryWrapper<FlightPlanEntity> listQuery = listFilter(actor, statusFilter, q, from, to);
            if ("etdAsc".equals(sortValue)) {
                listQuery.orderByAsc("etd_utc").orderByDesc("id");
            } else {
                listQuery.orderByDesc("created_at").orderByDesc("id");
            }
            listQuery.last("OFFSET " + offset + " ROWS FETCH NEXT " + pageSize + " ROWS ONLY");
            rows = planMapper.selectList(listQuery);
        }
        FlightPlanPage result = new FlightPlanPage();
        result.setItems(rows.stream().map(this::toListItem).toList());
        result.setPage(pageNo);
        result.setSize(pageSize);
        result.setTotal(total);
        return result;
    }

    public FlightPlanDetail get(String publicId) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        FlightPlanSnapshotEntity snapshot = plan.getCurrentVersion() != null && plan.getCurrentVersion() > 0
                ? findSnapshot(plan.getId(), plan.getCurrentVersion()) : null;
        return toDetail(plan, snapshot);
    }

    public PlanVersionList versions(String publicId) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        List<FlightPlanSnapshotEntity> snapshots = snapshotMapper.selectList(
                new QueryWrapper<FlightPlanSnapshotEntity>()
                        .eq("plan_id", plan.getId())
                        .eq("tenant_id", actor.tenantId())
                        .orderByDesc("version"));
        PlanVersionList list = new PlanVersionList();
        list.setItems(snapshots.stream().map(this::toVersionSummary).toList());
        return list;
    }

    public PlanVersionDetail version(String publicId, int version) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        FlightPlanSnapshotEntity snapshot = findSnapshot(plan.getId(), version);
        if (snapshot == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "版本不存在");
        }
        return toVersionDetail(snapshot);
    }

    public ResponseEntity<Resource> ofp(String publicId, String format, Integer version) {
        Actor actor = requireActor();
        String formatValue = format == null ? "html" : format.trim().toLowerCase(Locale.ROOT);
        if (!"html".equals(formatValue) && !"pdf".equals(formatValue)) {
            throw validation("format", "format 仅支持 html 或 pdf");
        }
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        int versionNumber = version != null ? version
                : (plan.getCurrentVersion() == null ? 0 : plan.getCurrentVersion());
        if (versionNumber <= 0) {
            throw new ApiException(ErrorCode.CONFLICT, "计划尚未计算，无 OFP 可导出");
        }
        FlightPlanSnapshotEntity snapshot = findSnapshot(plan.getId(), versionNumber);
        if (snapshot == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "版本不存在");
        }
        PlanVersionDetail detail = toVersionDetail(snapshot);
        OfpRenderer.OfpDocument doc = new OfpRenderer.OfpDocument(plan.getPlanNo(), plan.getStatus(),
                detail.getVersion(), detail.getInput(), detail.getResult());
        if ("pdf".equals(formatValue)) {
            byte[] pdf = ofpRenderer.renderPdf(doc);
            ByteArrayResource resource = new ByteArrayResource(pdf);
            enqueueExportAudit(actor, plan, versionNumber, formatValue);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                            .filename("OFP-" + plan.getPlanNo() + "-v" + versionNumber + ".pdf")
                            .build().toString())
                    .body(resource);
        }
        byte[] html = ofpRenderer.renderHtml(doc).getBytes(StandardCharsets.UTF_8);
        ByteArrayResource resource = new ByteArrayResource(html);
        enqueueExportAudit(actor, plan, versionNumber, formatValue);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename("OFP-" + plan.getPlanNo() + "-v" + versionNumber + ".html")
                        .build().toString())
                .body(resource);
    }

    public MessageResponse delete(String publicId) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        Instant now = Instant.now();
        if ("DRAFT".equals(plan.getStatus())) {
            int deleted = planMapper.softDeleteDraft(plan.getId(), actor.tenantId(), now);
            if (deleted == 0) {
                throw new ApiException(ErrorCode.CONFLICT, "计划状态已变化，请刷新后重试");
            }
            enqueuePlanAudit(actor, plan, "flightplan.deleted", Map.of("status", "DRAFT"));
            return new MessageResponse().message("草稿已删除");
        }
        if ("CALCULATED".equals(plan.getStatus())) {
            int archived = planMapper.updateStatus(plan.getId(), actor.tenantId(), "CALCULATED", "ARCHIVED", now);
            if (archived == 0) {
                throw new ApiException(ErrorCode.CONFLICT, "计划状态已变化，请刷新后重试");
            }
            enqueuePlanAudit(actor, plan, "flightplan.archived", Map.of("status", "ARCHIVED"));
            return new MessageResponse().message("计划已归档");
        }
        throw new ApiException(ErrorCode.CONFLICT, "已归档计划不可再次删除");
    }

    private QueryWrapper<FlightPlanEntity> listFilter(Actor actor, String statusFilter,
                                                      String q, LocalDate from, LocalDate to) {
        QueryWrapper<FlightPlanEntity> query = new QueryWrapper<>();
        query.eq("tenant_id", actor.tenantId()).eq("deleted", false);
        if (!"ALL".equals(statusFilter)) {
            query.eq("status", statusFilter);
        }
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            query.apply("(LOWER(plan_no) LIKE {0} OR LOWER(origin_icao) LIKE {0} OR LOWER(destination_icao) LIKE {0})", like);
        }
        if (from != null) {
            query.ge("created_at", from.atStartOfDay(ZoneOffset.UTC).toInstant());
        }
        if (to != null) {
            query.lt("created_at", to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
        }
        return query;
    }

    private FlightPlanEntity insertPlan(Actor actor, FlightPlanInput input, String inputJson,
                                        String status, int currentVersion) {
        Instant now = Instant.now();
        FlightPlanEntity plan = new FlightPlanEntity();
        plan.setPublicId("tmp-" + UUID.randomUUID().toString().substring(0, 16));
        plan.setTenantId(actor.tenantId());
        plan.setPlanNo(generatePlanNo(now));
        plan.setOriginIcao(input.getOrigin());
        plan.setDestinationIcao(input.getDestination());
        plan.setAircraftType(input.getAircraftType());
        plan.setRegistration(input.getRegistration());
        plan.setEtdUtc(input.getEtdUtc().toInstant());
        plan.setInputJson(inputJson);
        plan.setStatus(status);
        plan.setCurrentVersion(currentVersion);
        plan.setCreatedBy(actor.userId());
        plan.setCreatedAt(now);
        plan.setUpdatedAt(now);
        plan.setDeleted(false);
        // placeholder lock version gets saved as 0 by DB default only if null; set null so DB default applies
        plan.setLockVersion(null);
        planMapper.insert(plan);
        String publicId = PublicId.encode(ID_PREFIX, plan.getId());
        plan.setPublicId(publicId);
        planMapper.updateById(plan);
        plan.setLockVersion(0);
        return plan;
    }

    private TimedPrepared prepareMeasured(FlightPlanInput input, long tenantId, String planNo,
                                          boolean recordFailure) {
        long started = System.nanoTime();
        try {
            CalculationService.PreparedCalculation prepared = calculationService.prepare(input, tenantId);
            long elapsedMs = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
            return new TimedPrepared(prepared, elapsedMs);
        } catch (RuntimeException ex) {
            if (recordFailure) {
                recordCalcFailure(tenantId, planNo, ex);
            }
            throw ex;
        }
    }

    private void recordCalcFailure(long tenantId, String planNo, RuntimeException ex) {
        try {
            CalcFailureEntity failure = new CalcFailureEntity();
            failure.setTenantId(tenantId);
            failure.setPlanNo(planNo);
            failure.setErrorCode(errorCodeOf(ex));
            String message = ex.getMessage() == null || ex.getMessage().isBlank()
                    ? ex.getClass().getSimpleName() : ex.getMessage();
            failure.setMessage(message.length() > 500 ? message.substring(0, 500) : message);
            failure.setTraceId(TraceContext.currentTraceId());
            failure.setOccurredAt(Instant.now());
            calcFailureMapper.insert(failure);
        } catch (RuntimeException recordEx) {
            log.warn("Failed to record calculation failure: {}", recordEx.getClass().getSimpleName());
        }
    }

    private static String errorCodeOf(RuntimeException ex) {
        if (ex instanceof ApiException apiException) {
            return apiException.errorCode().code();
        }
        if (ex instanceof RestClientException) {
            return ErrorCode.SERVICE_UNAVAILABLE.code();
        }
        return ErrorCode.INTERNAL_ERROR.code();
    }

    private void insertSnapshot(FlightPlanEntity plan, Actor actor, int version, String action,
                                String inputJson, String resultJson, CalculationResultView result, long durationMs) {
        FlightPlanSnapshotEntity snapshot = new FlightPlanSnapshotEntity();
        snapshot.setPlanId(plan.getId());
        snapshot.setTenantId(actor.tenantId());
        snapshot.setVersion(version);
        snapshot.setTriggerAction(action);
        snapshot.setTriggeredBy(actor.userId());
        snapshot.setNavdataCycle(result.getMeta() == null ? "UNKNOWN" : result.getMeta().getNavdataCycle());
        snapshot.setWeatherSnapshotAt(result.getMeta() == null || result.getMeta().getWeatherSnapshotAt() == null
                ? Instant.now() : result.getMeta().getWeatherSnapshotAt().toInstant());
        snapshot.setInputJson(inputJson);
        snapshot.setResultJson(resultJson);
        snapshot.setCalculatedAt(result.getMeta() == null || result.getMeta().getCalculatedAt() == null
                ? Instant.now() : result.getMeta().getCalculatedAt().toInstant());
        snapshot.setDurationMs(durationMs);
        snapshot.setCreatedAt(Instant.now());
        snapshotMapper.insert(snapshot);
    }

    private void insertIdempotency(long tenantId, String operation, String key, String requestHash,
                                   long planId, FlightPlanDetail detail) {
        idempotencyMapper.insert(tenantId, operation, key, requestHash, planId, writeJson(detail));
    }

    private FlightPlanDetail findReplay(long tenantId, String operation, String key, String requestHash) {
        FlightPlanIdempotencyMapper.IdempotencyRecord existing =
                idempotencyMapper.find(tenantId, operation, key);
        if (existing == null) {
            return null;
        }
        if (!existing.requestHash().equals(requestHash)) {
            throw new ApiException(ErrorCode.CONFLICT, "幂等键已被使用且请求内容不一致");
        }
        return readJson(existing.responseJson(), FlightPlanDetail.class);
    }

    private void enqueueAudit(Actor actor, String action, FlightPlanDetail detail, Integer version) {
        if (detail == null) {
            return;
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("planNo", detail.getPlanNo());
        meta.put("status", detail.getStatus() == null ? null : detail.getStatus().getValue());
        meta.put("origin", detail.getInput() == null ? null : detail.getInput().getOrigin());
        meta.put("destination", detail.getInput() == null ? null : detail.getInput().getDestination());
        meta.put("aircraftType", detail.getInput() == null ? null : detail.getInput().getAircraftType());
        if (version != null) {
            meta.put("version", version);
        }
        outboxService.enqueueAudit(actor.tenantId(), actor.userId(), action, "flight_plan", detail.getId(), meta);
    }

    private void enqueueExportAudit(Actor actor, FlightPlanEntity plan, int version, String format) {
        try {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("planNo", plan.getPlanNo());
            meta.put("version", version);
            meta.put("format", format);
            outboxService.enqueueAudit(actor.tenantId(), actor.userId(), "flightplan.exported",
                    "flight_plan", plan.getPublicId(), meta);
        } catch (RuntimeException ex) {
            log.warn("Failed to enqueue export audit for plan {}: {}", plan.getPublicId(),
                    ex.getClass().getSimpleName());
        }
    }

    private void enqueuePlanAudit(Actor actor, FlightPlanEntity plan, String action, Map<String, Object> detail) {
        Map<String, Object> meta = new LinkedHashMap<>(detail);
        meta.put("planNo", plan.getPlanNo());
        outboxService.enqueueAudit(actor.tenantId(), actor.userId(), action, "flight_plan",
                plan.getPublicId(), meta);
    }

    private void publishPlanCalculated(long tenantId, FlightPlanDetail detail) {
        if (detail == null || detail.getInput() == null || detail.getResult() == null) {
            return;
        }
        try {
            String eventId = UUID.randomUUID().toString();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("planId", detail.getId());
            data.put("planNo", detail.getPlanNo());
            data.put("version", detail.getVersion());
            data.put("status", detail.getStatus() == null ? null : detail.getStatus().getValue());
            data.put("origin", detail.getInput().getOrigin());
            data.put("destination", detail.getInput().getDestination());
            data.put("aircraftType", detail.getInput().getAircraftType());
            data.put("calculatedAt", detail.getResult().getMeta().getCalculatedAt() == null
                    ? null : detail.getResult().getMeta().getCalculatedAt().toString());
            data.put("navdataCycle", detail.getResult().getMeta().getNavdataCycle());
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", eventId);
            envelope.put("event", "at-plan-calculated");
            envelope.put("occurredAt", Instant.now().toString());
            envelope.put("tenantId", PublicId.encode("tn", tenantId));
            envelope.put("data", data);
            messagePublisher.publish(PublishedMessage.of("at-plan-calculated", eventId, writeJson(envelope)));
        } catch (RuntimeException ex) {
            log.warn("Failed to publish at-plan-calculated event for plan {}: {}", detail.getId(), ex.getMessage());
        }
    }

    private void releaseQuotaQuietly(long tenantId, String quotaKey, String operation, String requestHash) {
        try {
            quotaClient.release(tenantId, quotaKey, operation, requestHash);
        } catch (RuntimeException ex) {
            log.warn("Failed to release quota reservation {} for tenant {}", quotaKey, tenantId, ex);
        }
    }

    private FlightPlanEntity findPlan(String publicId, long tenantId) {
        long id;
        try {
            id = PublicId.decode(ID_PREFIX, publicId);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.NOT_FOUND, "计划不存在或无权访问");
        }
        FlightPlanEntity plan = planMapper.selectOne(new QueryWrapper<FlightPlanEntity>()
                .eq("id", id)
                .eq("tenant_id", tenantId)
                .eq("deleted", false));
        if (plan == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "计划不存在或无权访问");
        }
        return plan;
    }

    private FlightPlanSnapshotEntity findSnapshot(long planId, int version) {
        return snapshotMapper.selectOne(new QueryWrapper<FlightPlanSnapshotEntity>()
                .eq("plan_id", planId)
                .eq("version", version));
    }

    private FlightPlanDetail toDetail(FlightPlanEntity plan, FlightPlanSnapshotEntity snapshot) {
        FlightPlanDetail detail = new FlightPlanDetail();
        detail.setId(plan.getPublicId());
        detail.setPlanNo(plan.getPlanNo());
        detail.setStatus(FlightPlanDetail.StatusEnum.fromValue(plan.getStatus()));
        detail.setVersion(plan.getCurrentVersion() == null ? 0 : plan.getCurrentVersion());
        detail.setInput(readJson(plan.getInputJson(), FlightPlanInput.class));
        if (snapshot != null) {
            detail.setResult(readJson(snapshot.getResultJson(), CalculationResultView.class));
            detail.setInput(readJson(snapshot.getInputJson(), FlightPlanInput.class));
        }
        detail.setCreatedBy(PublicId.encode("usr", plan.getCreatedBy()));
        detail.setCreatedAt(plan.getCreatedAt() == null ? null : plan.getCreatedAt().atOffset(ZoneOffset.UTC));
        detail.setUpdatedAt(plan.getUpdatedAt() == null ? null : plan.getUpdatedAt().atOffset(ZoneOffset.UTC));
        return detail;
    }

    private FlightPlanListItem toListItem(FlightPlanEntity plan) {
        FlightPlanListItem item = new FlightPlanListItem();
        item.setId(plan.getPublicId());
        item.setPlanNo(plan.getPlanNo());
        item.setOrigin(plan.getOriginIcao());
        item.setDestination(plan.getDestinationIcao());
        item.setAircraftType(plan.getAircraftType());
        item.setRegistration(plan.getRegistration());
        item.setEtdUtc(plan.getEtdUtc().atOffset(ZoneOffset.UTC));
        item.setStatus(FlightPlanListItem.StatusEnum.fromValue(plan.getStatus()));
        item.setVersion(plan.getCurrentVersion() == null ? 0 : plan.getCurrentVersion());
        item.setCreatedBy(PublicId.encode("usr", plan.getCreatedBy()));
        item.setCreatedAt(plan.getCreatedAt().atOffset(ZoneOffset.UTC));
        return item;
    }

    private PlanVersionSummary toVersionSummary(FlightPlanSnapshotEntity snapshot) {
        PlanVersionSummary summary = new PlanVersionSummary();
        summary.setVersion(snapshot.getVersion());
        summary.setCalculatedAt(snapshot.getCalculatedAt().atOffset(ZoneOffset.UTC));
        summary.setTriggeredBy(PublicId.encode("usr", snapshot.getTriggeredBy()));
        summary.setTriggerAction(PlanVersionSummary.TriggerActionEnum.fromValue(snapshot.getTriggerAction()));
        summary.setNavdataCycle(snapshot.getNavdataCycle());
        summary.setWeatherSnapshotAt(snapshot.getWeatherSnapshotAt().atOffset(ZoneOffset.UTC));
        return summary;
    }

    private PlanVersionDetail toVersionDetail(FlightPlanSnapshotEntity snapshot) {
        PlanVersionDetail detail = new PlanVersionDetail();
        detail.setVersion(snapshot.getVersion());
        detail.setCalculatedAt(snapshot.getCalculatedAt().atOffset(ZoneOffset.UTC));
        detail.setTriggeredBy(PublicId.encode("usr", snapshot.getTriggeredBy()));
        detail.setTriggerAction(PlanVersionDetail.TriggerActionEnum.fromValue(snapshot.getTriggerAction()));
        detail.setNavdataCycle(snapshot.getNavdataCycle());
        detail.setWeatherSnapshotAt(snapshot.getWeatherSnapshotAt().atOffset(ZoneOffset.UTC));
        detail.setInput(readJson(snapshot.getInputJson(), FlightPlanInput.class));
        detail.setResult(readJson(snapshot.getResultJson(), CalculationResultView.class));
        return detail;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize flight plan payload", ex);
        }
    }

    private <T> T readJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize flight plan payload", ex);
        }
    }

    private static String generatePlanNo(Instant now) {
        String random = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        return "FP-" + PLAN_DATE.format(now) + "-" + random;
    }

    private static String normalizeIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        String trimmed = idempotencyKey.trim();
        if (trimmed.length() > 128) {
            throw validation("Idempotency-Key", "Idempotency-Key 最长为 128 字符");
        }
        return trimmed;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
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
