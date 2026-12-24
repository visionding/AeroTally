package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.client.TenantPlanStatsClient;
import com.aerotally.iam.domain.mapper.SubscriptionMapper;
import com.aerotally.iam.domain.mapper.SubscriptionRow;
import com.aerotally.iam.generated.model.WorkspaceCounts;
import com.aerotally.iam.generated.model.WorkspaceRecentPlan;
import com.aerotally.iam.generated.model.WorkspaceSummary;
import com.aerotally.iam.generated.model.WorkspaceUsage;
import org.springframework.stereotype.Service;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class WorkspaceSummaryService {

    private static final String TENANT_ID_PREFIX = "tn";
    private static final String DEMO_NOTICE =
            "当前为演示环境（DEMO_DATA_NOT_FOR_DISPATCH），所有数据均为虚构演示数据，不作为实际飞行或签派依据。";

    private final SubscriptionMapper subscriptionMapper;
    private final TenantPlanStatsClient planStatsClient;

    public WorkspaceSummaryService(SubscriptionMapper subscriptionMapper,
                                   TenantPlanStatsClient planStatsClient) {
        this.subscriptionMapper = subscriptionMapper;
        this.planStatsClient = planStatsClient;
    }

    public WorkspaceSummary getSummary(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "当前会话未绑定租户");
        }
        long tenantId = actor.tenantId();
        SubscriptionRow subscription = subscriptionMapper.findSubscription(tenantId);
        int quota = subscription == null || subscription.getCalcQuota() == null ? 0 : subscription.getCalcQuota();
        int used = subscription == null || subscription.getUsedCalcCount() == null ? 0 : subscription.getUsedCalcCount();
        String period = YearMonth.now(ZoneOffset.UTC).toString();

        TenantPlanStatsClient.PlanStats stats = planStatsClient.fetch(
                PublicId.encode(TENANT_ID_PREFIX, tenantId));
        List<WorkspaceRecentPlan> recentPlans = stats.recentPlans().stream()
                .map(item -> new WorkspaceRecentPlan()
                        .id(item.id())
                        .planNo(item.planNo())
                        .origin(item.origin())
                        .destination(item.destination())
                        .etdUtc(item.etdUtc())
                        .status(WorkspaceRecentPlan.StatusEnum.fromValue(item.status()))
                        .createdAt(item.createdAt()))
                .toList();

        List<String> notices = new ArrayList<>();
        notices.add(DEMO_NOTICE);
        if (subscription == null) {
            notices.add("当前租户暂无订阅信息，计算用量不可用。");
        } else if (quota > 0 && used >= quota) {
            notices.add("本月计算配额已用尽，请联系租户管理员升级套餐。");
        } else if (quota > 0 && used * 5 >= quota * 4) {
            long percent = Math.round(used * 100.0 / quota);
            notices.add("本月计算配额已使用 " + percent + "%，请留意剩余额度。");
        }
        if (!stats.available()) {
            notices.add("飞行计划统计暂不可用，请稍后重试。");
        }

        return new WorkspaceSummary()
                .usage(new WorkspaceUsage()
                        .period(period)
                        .calcUsed(used)
                        .calcQuota(quota)
                        .remaining(Math.max(0, quota - used)))
                .counts(new WorkspaceCounts()
                        .draft(stats.draft())
                        .calculated(stats.calculated()))
                .recentPlans(recentPlans)
                .notices(notices);
    }
}
