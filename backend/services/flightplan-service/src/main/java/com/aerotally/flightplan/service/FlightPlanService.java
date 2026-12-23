package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.common.security.tenant.TenantContext;
import com.aerotally.flightplan.client.QuotaClient;
import com.aerotally.flightplan.domain.entity.FlightPlanEntity;
import com.aerotally.flightplan.domain.entity.FlightPlanSnapshotEntity;
import com.aerotally.flightplan.domain.mapper.FlightPlanMapper;
import com.aerotally.flightplan.domain.mapper.FlightPlanSnapshotMapper;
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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class FlightPlanService {

    private static final String ID_PREFIX = "fp";
    private static final String TRIGGER_CREATE = "CREATE";
    private static final String TRIGGER_RECALCULATE = "RECALCULATE";
    private static final DateTimeFormatter PLAN_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
            .withZone(ZoneOffset.UTC);

    private final FlightPlanMapper planMapper;
    private final FlightPlanSnapshotMapper snapshotMapper;
    private final CalculationService calculationService;
    private final QuotaClient quotaClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final OfpRenderer ofpRenderer = new OfpRenderer();

    public FlightPlanService(FlightPlanMapper planMapper,
                             FlightPlanSnapshotMapper snapshotMapper,
                             CalculationService calculationService,
                             QuotaClient quotaClient,
                             ObjectMapper objectMapper,
                             TransactionTemplate transactionTemplate) {
        this.planMapper = planMapper;
        this.snapshotMapper = snapshotMapper;
        this.calculationService = calculationService;
        this.quotaClient = quotaClient;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
    }

    private record Actor(long tenantId, long userId) {
    }

    public CalculationPreview preview(FlightPlanInput input) {
        Actor actor = requireActor();
        CalculationService.PreparedCalculation prepared = calculationService.prepare(input, actor.tenantId());
        CalculationPreview preview = new CalculationPreview();
        preview.setInput(prepared.input());
        preview.setResult(prepared.result());
        return preview;
    }

    public FlightPlanDetail create(CreateFlightPlanRequest request, String idempotencyKey) {
        Actor actor = requireActor();
        if (request == null || request.getInput() == null) {
            throw validation("input", "计算输入不能为空");
        }
        boolean draft = Boolean.TRUE.equals(request.getDraft())
                || Boolean.FALSE.equals(request.getCalculate());
        if (draft) {
            FlightPlanInput input = calculationService.normalizeAndValidateDraftInput(request.getInput(), actor.tenantId());
            String inputJson = writeJson(input);
            FlightPlanEntity plan = transactionTemplate.execute(status -> {
                FlightPlanEntity entity = insertPlan(actor, input, inputJson, "DRAFT", 0);
                return entity;
            });
            return toDetail(plan, null);
        }
        CalculationService.PreparedCalculation prepared = calculationService.prepare(request.getInput(), actor.tenantId());
        String inputJson = writeJson(prepared.input());
        quotaClient.consume(actor.tenantId(), keyOrRandom(idempotencyKey));
        String resultJson = writeJson(calculationService.withVersion(prepared.result(), 1));
        FlightPlanEntity plan = transactionTemplate.execute(status -> {
            FlightPlanEntity entity = insertPlan(actor, prepared.input(), inputJson, "CALCULATED", 1);
            insertSnapshot(entity, actor, 1, TRIGGER_CREATE, inputJson, resultJson, prepared.result());
            return entity;
        });
        return toDetail(plan, findSnapshot(plan.getId(), 1));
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
        return toDetail(refreshed, null);
    }

    public FlightPlanDetail recalculate(String publicId, String idempotencyKey) {
        Actor actor = requireActor();
        FlightPlanEntity plan = findPlan(publicId, actor.tenantId());
        if ("ARCHIVED".equals(plan.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "已归档计划不可重算");
        }
        FlightPlanInput input = readJson(plan.getInputJson(), FlightPlanInput.class);
        CalculationService.PreparedCalculation prepared = calculationService.prepare(input, actor.tenantId());
        quotaClient.consume(actor.tenantId(), keyOrRandom(idempotencyKey));
        int previousVersion = plan.getCurrentVersion() == null ? 0 : plan.getCurrentVersion();
        int nextVersion = previousVersion + 1;
        String inputJson = writeJson(prepared.input());
        String resultJson = writeJson(calculationService.withVersion(prepared.result(), nextVersion));
        FlightPlanEntity updated = transactionTemplate.execute(status -> {
            int promoted = planMapper.promoteCalculated(plan.getId(), actor.tenantId(), nextVersion,
                    previousVersion, Instant.now());
            if (promoted == 0) {
                throw new ApiException(ErrorCode.CONFLICT, "计划状态已变化，请刷新后重试");
            }
            insertSnapshot(plan, actor, nextVersion, TRIGGER_RECALCULATE, inputJson, resultJson, prepared.result());
            FlightPlanEntity refreshed = planMapper.selectById(plan.getId());
            refreshed.setInputJson(inputJson);
            return refreshed;
        });
        return toDetail(updated, findSnapshot(updated.getId(), nextVersion));
    }

    public FlightPlanPage list(String q, String status, LocalDate from, LocalDate to,
                               String sort, Integer page, Integer size) {
        Actor actor = requireActor();
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        if (pageNo < 1 || pageSize < 1 || pageSize > 100) {
            throw validation("page", "分页参数无效");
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
        if ("etdAsc".equals(sortValue)) {
            query.orderByAsc("etd_utc").orderByDesc("id");
        } else {
            query.orderByDesc("created_at").orderByDesc("id");
        }
        List<FlightPlanEntity> all = planMapper.selectList(query);
        long offset = (long) (pageNo - 1) * pageSize;
        int start = (int) Math.min(offset, all.size());
        int end = (int) Math.min((long) start + pageSize, all.size());
        FlightPlanPage result = new FlightPlanPage();
        result.setItems(all.subList(start, end).stream().map(this::toListItem).toList());
        result.setPage(pageNo);
        result.setSize(pageSize);
        result.setTotal((long) all.size());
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
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                            .filename("OFP-" + plan.getPlanNo() + "-v" + versionNumber + ".pdf")
                            .build().toString())
                    .body(resource);
        }
        byte[] html = ofpRenderer.renderHtml(doc).getBytes(StandardCharsets.UTF_8);
        ByteArrayResource resource = new ByteArrayResource(html);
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
            return new MessageResponse().message("草稿已删除");
        }
        if ("CALCULATED".equals(plan.getStatus())) {
            int archived = planMapper.updateStatus(plan.getId(), actor.tenantId(), "CALCULATED", "ARCHIVED", now);
            if (archived == 0) {
                throw new ApiException(ErrorCode.CONFLICT, "计划状态已变化，请刷新后重试");
            }
            return new MessageResponse().message("计划已归档");
        }
        throw new ApiException(ErrorCode.CONFLICT, "已归档计划不可再次删除");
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

    private void insertSnapshot(FlightPlanEntity plan, Actor actor, int version, String action,
                                String inputJson, String resultJson, CalculationResultView result) {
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
        snapshot.setCreatedAt(Instant.now());
        snapshotMapper.insert(snapshot);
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

    private static String keyOrRandom(String idempotencyKey) {
        return idempotencyKey == null || idempotencyKey.isBlank() ? UUID.randomUUID().toString() : idempotencyKey;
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
