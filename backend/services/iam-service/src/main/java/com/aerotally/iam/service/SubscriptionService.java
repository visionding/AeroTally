package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.mapper.SubscriptionMapper;
import com.aerotally.iam.domain.mapper.SubscriptionRow;
import com.aerotally.iam.domain.mapper.UsageRow;
import com.aerotally.iam.generated.model.Subscription;
import com.aerotally.iam.generated.model.UsagePage;
import com.aerotally.iam.generated.model.UsageRecord;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tenant subscription, quota state and usage ledger queries.
 */
@Service
public class SubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);
    private static final int MAX_PAGE = 10_000;

    private final SubscriptionMapper subscriptionMapper;
    private final ObjectMapper objectMapper;

    public SubscriptionService(SubscriptionMapper subscriptionMapper, ObjectMapper objectMapper) {
        this.subscriptionMapper = subscriptionMapper;
        this.objectMapper = objectMapper;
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
