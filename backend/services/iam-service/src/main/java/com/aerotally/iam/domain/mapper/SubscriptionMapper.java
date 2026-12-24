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
                   COALESCE(ts.quota_override, p.calc_quota) AS calc_quota,
                   ts.quota_override AS quota_override,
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

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM tenant_subscription ts
            JOIN tenant t ON t.id = ts.tenant_id
            JOIN subscription_plan p ON p.id = ts.plan_id
            <where>
              <if test="tenantId != null">AND ts.tenant_id = #{tenantId}</if>
              <if test="status != null">AND ts.status = #{status}</if>
            </where>
            </script>
            """)
    long countAllSubscriptions(@Param("tenantId") Long tenantId, @Param("status") String status);

    @Select("""
            <script>
            SELECT ts.tenant_id,
                   t.code AS tenant_code,
                   t.name AS tenant_name,
                   p.code AS plan_code,
                   p.name AS plan_name,
                   COALESCE(ts.quota_override, p.calc_quota) AS calc_quota,
                   ts.used_calc_count,
                   ts.status,
                   ts.starts_at,
                   ts.ends_at
            FROM tenant_subscription ts
            JOIN tenant t ON t.id = ts.tenant_id
            JOIN subscription_plan p ON p.id = ts.plan_id
            <where>
              <if test="tenantId != null">AND ts.tenant_id = #{tenantId}</if>
              <if test="status != null">AND ts.status = #{status}</if>
            </where>
            ORDER BY ts.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<SubscriptionRecordRow> findAllSubscriptions(@Param("tenantId") Long tenantId,
                                                     @Param("status") String status,
                                                     @Param("limit") int limit,
                                                     @Param("offset") long offset);
}
