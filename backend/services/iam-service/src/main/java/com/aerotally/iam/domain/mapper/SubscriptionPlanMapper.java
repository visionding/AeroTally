package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * Subscription plan catalog queries for the admin console.
 */
@Mapper
public interface SubscriptionPlanMapper {

    @Select("""
            SELECT id, code, name, description, features, calc_quota, price_cents, status
            FROM subscription_plan
            ORDER BY price_cents, id
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<PlanRow> findAllPlans();

    @Select("""
            SELECT id, code, name, description, features, calc_quota, price_cents, status
            FROM subscription_plan
            WHERE id = #{id}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PlanRow findPlanById(@Param("id") long id);

    @Select("""
            SELECT id, code, name, description, features, calc_quota, price_cents, status
            FROM subscription_plan
            WHERE code = #{code}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PlanRow findPlanByCode(@Param("code") String code);
}
