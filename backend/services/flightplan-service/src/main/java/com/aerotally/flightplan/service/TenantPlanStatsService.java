package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.flightplan.domain.entity.FlightPlanEntity;
import com.aerotally.flightplan.domain.mapper.FlightPlanMapper;
import com.aerotally.flightplan.generated.model.TenantPlanCounts;
import com.aerotally.flightplan.generated.model.TenantPlanStats;
import com.aerotally.flightplan.generated.model.TenantPlanStatsRecentPlan;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.util.List;

/**
 * Internal tenant plan statistics for the SaaS workspace summary.
 */
@Service
public class TenantPlanStatsService {

    private static final String TENANT_ID_PREFIX = "tn";
    private static final int RECENT_LIMIT = 5;

    private final FlightPlanMapper planMapper;

    public TenantPlanStatsService(FlightPlanMapper planMapper) {
        this.planMapper = planMapper;
    }

    public TenantPlanStats getStats(AuthUser actor, String tenantPublicId) {
        long tenantId = decodeTenantId(tenantPublicId);
        if (actor == null) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效");
        }
        if (!actor.platformAdmin() && (actor.tenantId() == null || actor.tenantId() != tenantId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "无权访问该租户统计");
        }
        long draft = count(tenantId, "DRAFT");
        long calculated = count(tenantId, "CALCULATED");
        List<FlightPlanEntity> recent = planMapper.selectList(new LambdaQueryWrapper<FlightPlanEntity>()
                .eq(FlightPlanEntity::getTenantId, tenantId)
                .eq(FlightPlanEntity::getDeleted, false)
                .orderByDesc(FlightPlanEntity::getCreatedAt)
                .orderByDesc(FlightPlanEntity::getId)
                .last("LIMIT " + RECENT_LIMIT));
        List<TenantPlanStatsRecentPlan> items = recent.stream()
                .map(plan -> new TenantPlanStatsRecentPlan()
                        .id(plan.getPublicId())
                        .planNo(plan.getPlanNo())
                        .origin(plan.getOriginIcao())
                        .destination(plan.getDestinationIcao())
                        .etdUtc(plan.getEtdUtc().atOffset(ZoneOffset.UTC))
                        .status(TenantPlanStatsRecentPlan.StatusEnum.fromValue(plan.getStatus()))
                        .createdAt(plan.getCreatedAt().atOffset(ZoneOffset.UTC)))
                .toList();
        return new TenantPlanStats()
                .counts(new TenantPlanCounts()
                        .draft((int) draft)
                        .calculated((int) calculated))
                .recentPlans(items);
    }

    private long count(long tenantId, String status) {
        Long value = planMapper.selectCount(new LambdaQueryWrapper<FlightPlanEntity>()
                .eq(FlightPlanEntity::getTenantId, tenantId)
                .eq(FlightPlanEntity::getDeleted, false)
                .eq(FlightPlanEntity::getStatus, status));
        return value == null ? 0L : value;
    }

    private static long decodeTenantId(String tenantPublicId) {
        try {
            return PublicId.decode(TENANT_ID_PREFIX, tenantPublicId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("tenantId", "租户标识格式无效");
        }
    }
}
