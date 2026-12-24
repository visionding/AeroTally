package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.common.security.tenant.TenantContext;
import com.aerotally.flightplan.domain.entity.FlightPlanEntity;
import com.aerotally.flightplan.domain.entity.FlightPlanSnapshotEntity;
import com.aerotally.flightplan.domain.mapper.FlightPlanMapper;
import com.aerotally.flightplan.domain.mapper.FlightPlanSnapshotMapper;
import com.aerotally.flightplan.generated.model.AlternateResult;
import com.aerotally.flightplan.generated.model.CalculationResultView;
import com.aerotally.flightplan.generated.model.CompareAlternateDiff;
import com.aerotally.flightplan.generated.model.CompareLegDiff;
import com.aerotally.flightplan.generated.model.CompareMetric;
import com.aerotally.flightplan.generated.model.ComparePlanRef;
import com.aerotally.flightplan.generated.model.CompareRequest;
import com.aerotally.flightplan.generated.model.CompareSide;
import com.aerotally.flightplan.generated.model.CompareWeight;
import com.aerotally.flightplan.generated.model.FlightPlanCompare;
import com.aerotally.flightplan.generated.model.LegResult;
import com.aerotally.flightplan.generated.model.WeightResult;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Compares two flight-plan snapshots (same plan versions or different plans) for the same tenant.
 */
@Service
public class FlightPlanCompareService {

    private static final String PLAN_ID_PREFIX = "fp";

    private final FlightPlanMapper planMapper;
    private final FlightPlanSnapshotMapper snapshotMapper;
    private final ObjectMapper objectMapper;

    public FlightPlanCompareService(FlightPlanMapper planMapper,
                                    FlightPlanSnapshotMapper snapshotMapper,
                                    ObjectMapper objectMapper) {
        this.planMapper = planMapper;
        this.snapshotMapper = snapshotMapper;
        this.objectMapper = objectMapper;
    }

    private record Actor(long tenantId) {
    }

    private record ResolvedSide(FlightPlanEntity plan, FlightPlanSnapshotEntity snapshot, CalculationResultView result) {
    }

    public FlightPlanCompare compare(CompareRequest request) {
        Actor actor = requireActor();
        if (request == null || request.getLeft() == null || request.getRight() == null) {
            throw validation("left", "必须同时提供 left 与 right 对比对象");
        }
        ResolvedSide left = resolve(actor.tenantId(), request.getLeft(), "left");
        ResolvedSide right = resolve(actor.tenantId(), request.getRight(), "right");

        FlightPlanCompare compare = new FlightPlanCompare();
        compare.setLeft(toSide(left));
        compare.setRight(toSide(right));
        compare.setSummary(compareSummary(left.result(), right.result()));
        compare.setLegs(compareLegs(left.result().getLegs(), right.result().getLegs()));
        compare.setFuel(compareFuel(left.result(), right.result()));
        compare.setWeight(compareWeight(left.result().getWeight(), right.result().getWeight()));
        compare.setAlternates(compareAlternates(left.result().getAlternates(), right.result().getAlternates()));
        return compare;
    }

    private ResolvedSide resolve(long tenantId, ComparePlanRef ref, String field) {
        long planId;
        try {
            planId = PublicId.decode(PLAN_ID_PREFIX, ref.getPlanId());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.NOT_FOUND, "计划不存在或无权访问");
        }
        FlightPlanEntity plan = planMapper.selectOne(new QueryWrapper<FlightPlanEntity>()
                .eq("id", planId)
                .eq("tenant_id", tenantId)
                .eq("deleted", false));
        if (plan == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "计划不存在或无权访问");
        }
        Integer requestedVersion = ref.getVersion();
        if (requestedVersion != null && requestedVersion < 1) {
            throw validation(field + ".version", "版本号必须大于等于 1");
        }
        int version;
        if (requestedVersion != null) {
            version = requestedVersion;
        } else {
            version = plan.getCurrentVersion() == null ? 0 : plan.getCurrentVersion();
            if (version <= 0) {
                throw new ApiException(ErrorCode.CONFLICT, "计划尚未计算，无法对比");
            }
        }
        FlightPlanSnapshotEntity snapshot = snapshotMapper.selectOne(new QueryWrapper<FlightPlanSnapshotEntity>()
                .eq("plan_id", plan.getId())
                .eq("tenant_id", tenantId)
                .eq("version", version));
        if (snapshot == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "版本不存在");
        }
        return new ResolvedSide(plan, snapshot, readResult(snapshot.getResultJson()));
    }

    private CompareSide toSide(ResolvedSide side) {
        CompareSide result = new CompareSide();
        result.setPlanId(side.plan().getPublicId());
        result.setPlanNo(side.plan().getPlanNo());
        result.setVersion(side.snapshot().getVersion());
        result.setOrigin(side.plan().getOriginIcao());
        result.setDestination(side.plan().getDestinationIcao());
        result.setAircraftType(side.plan().getAircraftType());
        result.setRegistration(side.plan().getRegistration());
        result.setEtdUtc(side.plan().getEtdUtc().atOffset(ZoneOffset.UTC));
        result.setCalculatedAt(side.snapshot().getCalculatedAt().atOffset(ZoneOffset.UTC));
        result.setNavdataCycle(side.snapshot().getNavdataCycle());
        return result;
    }

    private static List<CompareMetric> compareSummary(CalculationResultView left, CalculationResultView right) {
        List<CompareMetric> items = new ArrayList<>();
        items.add(metric("distanceNm", left.getSummary().getDistanceNm(), right.getSummary().getDistanceNm()));
        items.add(metric("flightTimeMin", left.getSummary().getFlightTimeMin(), right.getSummary().getFlightTimeMin()));
        items.add(metric("blockTimeMin", left.getSummary().getBlockTimeMin(), right.getSummary().getBlockTimeMin()));
        items.add(metric("takeoffFuelKg", left.getSummary().getTakeoffFuelKg(), right.getSummary().getTakeoffFuelKg()));
        items.add(metric("tripFuelKg", left.getSummary().getTripFuelKg(), right.getSummary().getTripFuelKg()));
        items.add(metric("landingFuelKg", left.getSummary().getLandingFuelKg(), right.getSummary().getLandingFuelKg()));
        return items;
    }

    private static List<CompareMetric> compareFuel(CalculationResultView left, CalculationResultView right) {
        List<CompareMetric> items = new ArrayList<>();
        items.add(metric("taxiKg", left.getFuel().getTaxiKg(), right.getFuel().getTaxiKg()));
        items.add(metric("tripKg", left.getFuel().getTripKg(), right.getFuel().getTripKg()));
        items.add(metric("contingencyKg", left.getFuel().getContingencyKg(), right.getFuel().getContingencyKg()));
        items.add(metric("alternateKg", left.getFuel().getAlternateKg(), right.getFuel().getAlternateKg()));
        items.add(metric("finalReserveKg", left.getFuel().getFinalReserveKg(), right.getFuel().getFinalReserveKg()));
        items.add(metric("extraKg", left.getFuel().getExtraKg(), right.getFuel().getExtraKg()));
        items.add(metric("tankeringKg", left.getFuel().getTankeringKg(), right.getFuel().getTankeringKg()));
        items.add(metric("takeoffFuelKg", left.getFuel().getTakeoffFuelKg(), right.getFuel().getTakeoffFuelKg()));
        items.add(metric("landingFuelKg", left.getFuel().getLandingFuelKg(), right.getFuel().getLandingFuelKg()));
        return items;
    }

    private static CompareWeight compareWeight(WeightResult left, WeightResult right) {
        CompareWeight weight = new CompareWeight();
        List<CompareMetric> items = new ArrayList<>();
        items.add(metric("dowKg", left.getDowKg(), right.getDowKg()));
        items.add(metric("zfwKg", left.getZfwKg(), right.getZfwKg()));
        items.add(metric("towKg", left.getTowKg(), right.getTowKg()));
        items.add(metric("lwKg", left.getLwKg(), right.getLwKg()));
        items.add(metric("mtowKg", left.getMtowKg(), right.getMtowKg()));
        items.add(metric("mlwKg", left.getMlwKg(), right.getMlwKg()));
        items.add(metric("mzfwKg", left.getMzfwKg(), right.getMzfwKg()));
        items.add(metric("maxFuelKg", left.getMaxFuelKg(), right.getMaxFuelKg()));
        items.add(metric("maxPayloadKg", left.getMaxPayloadKg(), right.getMaxPayloadKg()));
        weight.setItems(items);
        weight.setLeftLimitsOk(left.getLimitsOk());
        weight.setRightLimitsOk(right.getLimitsOk());
        weight.setLeftLimitingFactor(left.getLimitingFactor() == null ? null : left.getLimitingFactor().getValue());
        weight.setRightLimitingFactor(right.getLimitingFactor() == null ? null : right.getLimitingFactor().getValue());
        return weight;
    }

    private static List<CompareLegDiff> compareLegs(List<LegResult> leftLegs, List<LegResult> rightLegs) {
        List<LegResult> safeLeft = leftLegs == null ? List.of() : leftLegs;
        List<LegResult> safeRight = rightLegs == null ? List.of() : rightLegs;
        int count = Math.max(safeLeft.size(), safeRight.size());
        List<CompareLegDiff> diffs = new ArrayList<>(count);
        for (int index = 0; index < count; index += 1) {
            LegResult left = index < safeLeft.size() ? safeLeft.get(index) : null;
            LegResult right = index < safeRight.size() ? safeRight.get(index) : null;
            CompareLegDiff diff = new CompareLegDiff();
            if (left == null && right != null) {
                diff.setStatus(CompareLegDiff.StatusEnum.ADDED);
                diff.setChangedFields(List.of());
                diff.setRight(right);
            } else if (left != null && right == null) {
                diff.setStatus(CompareLegDiff.StatusEnum.REMOVED);
                diff.setChangedFields(List.of());
                diff.setLeft(left);
            } else if (left != null) {
                List<String> changed = changedLegFields(left, right);
                diff.setStatus(changed.isEmpty() ? CompareLegDiff.StatusEnum.UNCHANGED : CompareLegDiff.StatusEnum.CHANGED);
                diff.setChangedFields(changed);
                diff.setLeft(left);
                diff.setRight(right);
            }
            diffs.add(diff);
        }
        return diffs;
    }

    private static List<String> changedLegFields(LegResult left, LegResult right) {
        List<String> changed = new ArrayList<>();
        addIfChanged(changed, "from", left.getFrom(), right.getFrom());
        addIfChanged(changed, "to", left.getTo(), right.getTo());
        addIfChanged(changed, "airway", left.getAirway(), right.getAirway());
        addIfChanged(changed, "distanceNm", left.getDistanceNm(), right.getDistanceNm());
        addIfChanged(changed, "trueCourseDeg", left.getTrueCourseDeg(), right.getTrueCourseDeg());
        addIfChanged(changed, "windDirDeg", left.getWindDirDeg(), right.getWindDirDeg());
        addIfChanged(changed, "windKt", left.getWindKt(), right.getWindKt());
        addIfChanged(changed, "groundSpeedKt", left.getGroundSpeedKt(), right.getGroundSpeedKt());
        addIfChanged(changed, "timeMin", left.getTimeMin(), right.getTimeMin());
        addIfChanged(changed, "fuelKg", left.getFuelKg(), right.getFuelKg());
        addIfChanged(changed, "altitudeFt", left.getAltitudeFt(), right.getAltitudeFt());
        return changed;
    }

    private static List<CompareAlternateDiff> compareAlternates(List<AlternateResult> leftAlts,
                                                                List<AlternateResult> rightAlts) {
        Map<String, AlternateResult> leftMap = new LinkedHashMap<>();
        if (leftAlts != null) {
            for (AlternateResult alt : leftAlts) {
                if (alt != null && alt.getIcao() != null) {
                    leftMap.put(alt.getIcao(), alt);
                }
            }
        }
        Map<String, AlternateResult> rightMap = new LinkedHashMap<>();
        if (rightAlts != null) {
            for (AlternateResult alt : rightAlts) {
                if (alt != null && alt.getIcao() != null) {
                    rightMap.put(alt.getIcao(), alt);
                }
            }
        }
        List<String> icaos = new ArrayList<>(leftMap.keySet());
        for (String icao : rightMap.keySet()) {
            if (!leftMap.containsKey(icao)) {
                icaos.add(icao);
            }
        }
        List<CompareAlternateDiff> diffs = new ArrayList<>();
        for (String icao : icaos) {
            AlternateResult left = leftMap.get(icao);
            AlternateResult right = rightMap.get(icao);
            CompareAlternateDiff diff = new CompareAlternateDiff();
            diff.setIcao(icao);
            if (left == null && right != null) {
                diff.setStatus(CompareAlternateDiff.StatusEnum.ADDED);
                diff.setChangedFields(List.of());
                diff.setRight(right);
            } else if (left != null && right == null) {
                diff.setStatus(CompareAlternateDiff.StatusEnum.REMOVED);
                diff.setChangedFields(List.of());
                diff.setLeft(left);
            } else if (left != null) {
                List<String> changed = changedAlternateFields(left, right);
                diff.setStatus(changed.isEmpty()
                        ? CompareAlternateDiff.StatusEnum.UNCHANGED : CompareAlternateDiff.StatusEnum.CHANGED);
                diff.setChangedFields(changed);
                diff.setLeft(left);
                diff.setRight(right);
            }
            diffs.add(diff);
        }
        return diffs;
    }

    private static List<String> changedAlternateFields(AlternateResult left, AlternateResult right) {
        List<String> changed = new ArrayList<>();
        addIfChanged(changed, "rank", left.getRank(), right.getRank());
        addIfChanged(changed, "name", left.getName(), right.getName());
        addIfChanged(changed, "distanceNm", left.getDistanceNm(), right.getDistanceNm());
        addIfChanged(changed, "weatherOk", left.getWeatherOk(), right.getWeatherOk());
        addIfChanged(changed, "score", left.getScore(), right.getScore());
        addIfChanged(changed, "reason", left.getReason(), right.getReason());
        return changed;
    }

    private static void addIfChanged(List<String> changed, String field, Object left, Object right) {
        if (left instanceof Number l && right instanceof Number r) {
            if (Double.compare(l.doubleValue(), r.doubleValue()) != 0) {
                changed.add(field);
            }
            return;
        }
        if (!Objects.equals(left, right)) {
            changed.add(field);
        }
    }

    private static CompareMetric metric(String key, Number left, Number right) {
        double leftValue = left == null ? 0 : left.doubleValue();
        double rightValue = right == null ? 0 : right.doubleValue();
        double delta = rightValue - leftValue;
        if (delta == 0.0) {
            delta = 0.0;
        }
        CompareMetric metric = new CompareMetric();
        metric.setKey(key);
        metric.setLeft(BigDecimal.valueOf(leftValue));
        metric.setRight(BigDecimal.valueOf(rightValue));
        metric.setDelta(BigDecimal.valueOf(delta));
        return metric;
    }

    private CalculationResultView readResult(String resultJson) {
        try {
            return objectMapper.readValue(resultJson, CalculationResultView.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize flight plan snapshot", ex);
        }
    }

    private static Actor requireActor() {
        TenantContext.Context tenant = TenantContext.current();
        if (tenant == null || tenant.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "请先选择租户");
        }
        AuthUser user = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        return new Actor(tenant.tenantId());
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
