package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface SubscriptionMapper {

    @Select("""
            SELECT p.code AS plan_code,
                   p.name AS plan_name,
                   p.features AS features,
                   p.calc_quota AS calc_quota,
                   ts.status AS status,
                   ts.starts_at AS starts_at,
                   ts.ends_at AS ends_at,
                   ts.used_calc_count AS used_calc_count
            FROM tenant_subscription ts
            JOIN subscription_plan p ON p.id = ts.plan_id
            WHERE ts.tenant_id = #{tenantId}
            """)
    SubscriptionRow findSubscription(@Param("tenantId") long tenantId);

    @Select("""
            SELECT COUNT(*)
            FROM quota_consume_idempotency
            WHERE tenant_id = #{tenantId}
              AND created_at >= #{from}
              AND created_at < #{toExclusive}
            """)
    long countUsage(@Param("tenantId") long tenantId,
                    @Param("from") OffsetDateTime from,
                    @Param("toExclusive") OffsetDateTime toExclusive);

    @Select("""
            SELECT idempotency_key, operation, units, created_at, refunded
            FROM quota_consume_idempotency
            WHERE tenant_id = #{tenantId}
              AND created_at >= #{from}
              AND created_at < #{toExclusive}
            ORDER BY created_at DESC, idempotency_key DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<UsageRow> findUsage(@Param("tenantId") long tenantId,
                             @Param("from") OffsetDateTime from,
                             @Param("toExclusive") OffsetDateTime toExclusive,
                             @Param("limit") int limit,
                             @Param("offset") long offset);
}
