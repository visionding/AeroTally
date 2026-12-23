package com.aerotally.flightplan.domain.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface FlightPlanIdempotencyMapper {

    @Select("""
            SELECT tenant_id, operation, idempotency_key, request_hash, plan_id, response_json
            FROM flight_plan_idempotency
            WHERE tenant_id = #{tenantId}
              AND operation = #{operation}
              AND idempotency_key = #{idempotencyKey}
            """)
    IdempotencyRecord find(@Param("tenantId") long tenantId,
                           @Param("operation") String operation,
                           @Param("idempotencyKey") String idempotencyKey);

    @Insert("""
            INSERT INTO flight_plan_idempotency
                (tenant_id, operation, idempotency_key, request_hash, plan_id, response_json)
            VALUES
                (#{tenantId}, #{operation}, #{idempotencyKey}, #{requestHash}, #{planId}, #{responseJson})
            """)
    int insert(@Param("tenantId") long tenantId,
               @Param("operation") String operation,
               @Param("idempotencyKey") String idempotencyKey,
               @Param("requestHash") String requestHash,
               @Param("planId") long planId,
               @Param("responseJson") String responseJson);

    record IdempotencyRecord(long tenantId, String operation, String idempotencyKey,
                             String requestHash, long planId, String responseJson) {
    }
}
