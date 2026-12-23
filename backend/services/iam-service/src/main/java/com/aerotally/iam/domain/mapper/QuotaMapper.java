package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface QuotaMapper {

    @Select("""
            SELECT ts.tenant_id AS tenant_id,
                   ts.used_calc_count AS used_calc_count,
                   p.calc_quota AS calc_quota
            FROM tenant_subscription ts
            JOIN subscription_plan p ON p.id = ts.plan_id
            WHERE ts.tenant_id = #{tenantId}
              AND ts.status = 'ACTIVE'
            """)
    QuotaState findState(@Param("tenantId") long tenantId);

    @Update("""
            UPDATE tenant_subscription ts
            SET used_calc_count = used_calc_count + #{units}
            WHERE ts.tenant_id = #{tenantId}
              AND ts.status = 'ACTIVE'
              AND used_calc_count + #{units} <= (
                  SELECT p.calc_quota FROM subscription_plan p WHERE p.id = ts.plan_id
              )
            """)
    int consumeIfAvailable(@Param("tenantId") long tenantId, @Param("units") int units);

    @Select("""
            SELECT tenant_id, idempotency_key, units, used_after, quota_after
            FROM quota_consume_idempotency
            WHERE tenant_id = #{tenantId} AND idempotency_key = #{idempotencyKey}
            """)
    QuotaIdempotency findIdempotency(@Param("tenantId") long tenantId,
                                     @Param("idempotencyKey") String idempotencyKey);

    @Insert("""
            INSERT INTO quota_consume_idempotency
                (tenant_id, idempotency_key, units, used_after, quota_after)
            VALUES
                (#{tenantId}, #{idempotencyKey}, #{units}, #{usedAfter}, #{quotaAfter})
            """)
    int insertIdempotency(@Param("tenantId") long tenantId,
                          @Param("idempotencyKey") String idempotencyKey,
                          @Param("units") int units,
                          @Param("usedAfter") int usedAfter,
                          @Param("quotaAfter") int quotaAfter);

    record QuotaState(long tenantId, int usedCalcCount, int calcQuota) {
    }

    record QuotaIdempotency(long tenantId, String idempotencyKey, int units, int usedAfter, int quotaAfter) {
    }
}
