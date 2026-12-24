package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.mapper.PlanRow;
import com.aerotally.iam.domain.mapper.SubscriptionMapper;
import com.aerotally.iam.domain.mapper.SubscriptionOrderMapper;
import com.aerotally.iam.domain.mapper.SubscriptionOrderRow;
import com.aerotally.iam.domain.mapper.SubscriptionPlanMapper;
import com.aerotally.iam.domain.mapper.SubscriptionRow;
import com.aerotally.iam.domain.mapper.UsageRow;
import com.aerotally.iam.generated.model.CreateSubscriptionOrderRequest;
import com.aerotally.iam.generated.model.Subscription;
import com.aerotally.iam.generated.model.SubscriptionOrder;
import com.aerotally.iam.generated.model.SubscriptionPlan;
import com.aerotally.iam.generated.model.UsagePage;
import com.aerotally.iam.generated.model.UsageRecord;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tenant subscription, quota state and usage ledger queries.
 */
@Service
public class SubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);
    private static final int MAX_PAGE = 10_000;
    private static final Pattern PLAN_CODE = Pattern.compile("^[a-z0-9-]{1,32}$");
    private static final DateTimeFormatter ORDER_TIME =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);

    private final SubscriptionMapper subscriptionMapper;
    private final SubscriptionOrderMapper orderMapper;
    private final SubscriptionPlanMapper planMapper;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;

    public SubscriptionService(SubscriptionMapper subscriptionMapper,
                               SubscriptionOrderMapper orderMapper,
                               SubscriptionPlanMapper planMapper,
                               ObjectMapper objectMapper,
                               AuditLogService auditLogService) {
        this.subscriptionMapper = subscriptionMapper;
        this.orderMapper = orderMapper;
        this.planMapper = planMapper;
        this.objectMapper = objectMapper;
        this.auditLogService = auditLogService;
    }

    public Subscription getSubscription(AuthUser actor) {
        long tenantId = requireTenant(actor);
        SubscriptionRow row = subscriptionMapper.findSubscription(tenantId);
        if (row == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "当前租户暂无订阅信息");
        }
        int quota = row.getCalcQuota() == null ? 0 : row.getCalcQuota();
        int used = row.getUsedCalcCount() == null ? 0 : row.getUsedCalcCount();
        Subscription subscription = new Subscription()
                .planCode(row.getPlanCode())
                .planName(row.getPlanName())
                .status(row.getStatus())
                .startsAt(row.getStartsAt())
                .calcQuotaMonthly(quota)
                .calcUsed(used)
                .remaining(Math.max(0, quota - used))
                .features(parseFeatures(row.getFeatures()));
        if (row.getEndsAt() != null) {
            subscription.endsAt(row.getEndsAt());
        }
        return subscription;
    }

    public UsagePage listUsage(AuthUser actor, LocalDate from, LocalDate to, Integer page, Integer size) {
        long tenantId = requireTenant(actor);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate effectiveTo = to == null ? today : to;
        LocalDate effectiveFrom = from == null ? effectiveTo.withDayOfMonth(1) : from;
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw validation("from", "from 不能晚于 to");
        }
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        if (pageNo < 1 || pageNo > MAX_PAGE) {
            throw validation("page", "page 必须在 1.." + MAX_PAGE + " 之间");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw validation("size", "size 必须在 1..100 之间");
        }
        OffsetDateTime fromTime = effectiveFrom.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime toExclusive = effectiveTo.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        long total = subscriptionMapper.countUsage(tenantId, fromTime, toExclusive);
        long offset = (long) (pageNo - 1) * pageSize;
        List<UsageRecord> items = offset >= total
                ? List.of()
                : subscriptionMapper.findUsage(tenantId, fromTime, toExclusive, pageSize, offset).stream()
                .map(SubscriptionService::toUsageRecord)
                .toList();
        return new UsagePage()
                .items(items)
                .page(pageNo)
                .size(pageSize)
                .total((int) Math.min(Integer.MAX_VALUE, total));
    }

    public List<SubscriptionPlan> listPlans(AuthUser actor) {
        if (actor != null && actor.platformAdmin() && actor.hasPermission("tenant:manage")) {
            return planMapper.findAllPlans().stream()
                    .map(row -> toPlan(row))
                    .toList();
        }
        requireTenant(actor);
        return orderMapper.findActivePlans().stream().map(this::toPlan).toList();
    }

    public List<SubscriptionOrder> listOrders(AuthUser actor) {
        long tenantId = requireTenant(actor);
        return orderMapper.findOrders(tenantId).stream().map(SubscriptionService::toOrder).toList();
    }

    @Transactional
    public SubscriptionOrder createOrder(AuthUser actor, CreateSubscriptionOrderRequest request) {
        long tenantId = requireTenant(actor);
        String planCode = request == null || request.getPlanCode() == null
                ? "" : request.getPlanCode().trim().toLowerCase(Locale.ROOT);
        if (!PLAN_CODE.matcher(planCode).matches()) {
            throw validation("planCode", "套餐代码格式无效");
        }
        PlanRow plan = orderMapper.findActivePlanByCode(planCode);
        if (plan == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "套餐不存在或已停用");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
        String orderNo = "ORD-" + ORDER_TIME.format(now) + "-"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        int amount = plan.getPriceCents() == null ? 0 : plan.getPriceCents();
        orderMapper.insertOrder(orderNo, tenantId, actor.userId(), plan.getId(), amount, "CNY", now);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("orderNo", orderNo);
        detail.put("planCode", plan.getCode());
        detail.put("amountCents", amount);
        auditLogService.record(tenantId, actor.userId(), "subscription.order.created", "subscription_order",
                orderNo, AuditLogService.RESULT_SUCCESS, detail);
        return toOrder(requireOrder(tenantId, orderNo));
    }

    @Transactional
    public SubscriptionOrder payOrder(AuthUser actor, String orderNo) {
        long tenantId = requireTenant(actor);
        SubscriptionOrderRow order = requireOrder(tenantId, orderNo);
        if ("PAID".equals(order.getStatus())) {
            return toOrder(order);
        }
        if (!"PENDING".equals(order.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "订单状态不允许支付");
        }
        OffsetDateTime paidAt = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
        int marked = orderMapper.markOrderPaid(tenantId, orderNo, paidAt);
        if (marked == 0) {
            SubscriptionOrderRow latest = requireOrder(tenantId, orderNo);
            if ("PAID".equals(latest.getStatus())) {
                return toOrder(latest);
            }
            throw new ApiException(ErrorCode.CONFLICT, "订单状态不允许支付");
        }
        OffsetDateTime endsAt = paidAt.plusMonths(1);
        int updated = orderMapper.updateTenantSubscription(tenantId, order.getPlanId(), paidAt, endsAt);
        if (updated == 0) {
            orderMapper.insertTenantSubscription(tenantId, order.getPlanId(), paidAt, endsAt);
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("orderNo", orderNo);
        detail.put("planCode", order.getPlanCode());
        detail.put("amountCents", order.getAmountCents());
        detail.put("paymentProvider", "DEMO");
        auditLogService.record(tenantId, actor.userId(), "subscription.order.paid", "subscription_order",
                orderNo, AuditLogService.RESULT_SUCCESS, detail);
        return toOrder(requireOrder(tenantId, orderNo));
    }

    private SubscriptionOrderRow requireOrder(long tenantId, String orderNo) {
        SubscriptionOrderRow row = orderNo == null || orderNo.isBlank()
                ? null : orderMapper.findOrder(tenantId, orderNo.trim());
        if (row == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return row;
    }

    private SubscriptionPlan toPlan(PlanRow row) {
        SubscriptionPlan plan = new SubscriptionPlan()
                .id(PublicId.encode(PlatformAdminService.PLAN_ID_PREFIX, row.getId()))
                .code(row.getCode())
                .name(row.getName())
                .priceCents(row.getPriceCents() == null ? 0 : row.getPriceCents())
                .calcQuotaMonthly(row.getCalcQuota() == null ? 0 : row.getCalcQuota())
                .features(parseFeatures(row.getFeatures()))
                .status("ACTIVE".equals(row.getStatus())
                        ? SubscriptionPlan.StatusEnum.ACTIVE : SubscriptionPlan.StatusEnum.INACTIVE);
        if (row.getDescription() != null) {
            plan.description(row.getDescription());
        }
        return plan;
    }

    private static SubscriptionOrder toOrder(SubscriptionOrderRow row) {
        SubscriptionOrder order = new SubscriptionOrder()
                .orderNo(row.getOrderNo())
                .planCode(row.getPlanCode())
                .planName(row.getPlanName())
                .amountCents(row.getAmountCents() == null ? 0 : row.getAmountCents())
                .currency(row.getCurrency() == null ? "CNY" : row.getCurrency())
                .status(statusOf(row.getStatus()))
                .paymentProvider(SubscriptionOrder.PaymentProviderEnum.DEMO)
                .createdAt(row.getCreatedAt());
        if (row.getPaidAt() != null) {
            order.paidAt(row.getPaidAt());
        }
        return order;
    }

    private static SubscriptionOrder.StatusEnum statusOf(String status) {
        if ("PAID".equals(status)) {
            return SubscriptionOrder.StatusEnum.PAID;
        }
        if ("CANCELLED".equals(status)) {
            return SubscriptionOrder.StatusEnum.CANCELLED;
        }
        return SubscriptionOrder.StatusEnum.PENDING;
    }

    private static UsageRecord toUsageRecord(UsageRow row) {
        boolean refunded = Boolean.TRUE.equals(row.getRefunded());
        return new UsageRecord()
                .id(row.getIdempotencyKey())
                .occurredAt(row.getCreatedAt())
                .action(row.getOperation() == null ? "UNKNOWN" : row.getOperation())
                .target(row.getIdempotencyKey())
                .units(row.getUnits() == null ? 0 : row.getUnits())
                .status(refunded ? UsageRecord.StatusEnum.REFUNDED : UsageRecord.StatusEnum.SUCCEEDED);
    }

    private Map<String, Boolean> parseFeatures(String raw) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Boolean> parsed = objectMapper.readValue(raw, new TypeReference<LinkedHashMap<String, Boolean>>() {
            });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception ex) {
            log.warn("Invalid subscription features JSON: {}", ex.getMessage());
            return new LinkedHashMap<>();
        }
    }

    private static long requireTenant(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "当前会话未绑定租户");
        }
        return actor.tenantId();
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
