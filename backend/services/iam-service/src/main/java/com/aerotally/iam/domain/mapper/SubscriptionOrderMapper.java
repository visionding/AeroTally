package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface SubscriptionOrderMapper {

    @Select("""
            SELECT id, code, name, description, features, calc_quota, price_cents, status
            FROM subscription_plan
            WHERE status = 'ACTIVE'
            ORDER BY price_cents, id
            """)
    List<PlanRow> findActivePlans();

    @Select("""
            SELECT id, code, name, description, features, calc_quota, price_cents, status
            FROM subscription_plan
            WHERE code = #{code} AND status = 'ACTIVE'
            """)
    PlanRow findActivePlanByCode(@Param("code") String code);

    @Select("""
            SELECT o.order_no,
                   o.plan_id,
                   p.code AS plan_code,
                   p.name AS plan_name,
                   o.amount_cents,
                   o.currency,
                   o.status,
                   o.payment_provider,
                   o.created_at,
                   o.paid_at
            FROM subscription_order o
            JOIN subscription_plan p ON p.id = o.plan_id
            WHERE o.tenant_id = #{tenantId}
            ORDER BY o.created_at DESC, o.id DESC
            LIMIT 20
            """)
    List<SubscriptionOrderRow> findOrders(@Param("tenantId") long tenantId);

    @Select("""
            SELECT o.order_no,
                   o.plan_id,
                   p.code AS plan_code,
                   p.name AS plan_name,
                   o.amount_cents,
                   o.currency,
                   o.status,
                   o.payment_provider,
                   o.created_at,
                   o.paid_at
            FROM subscription_order o
            JOIN subscription_plan p ON p.id = o.plan_id
            WHERE o.tenant_id = #{tenantId} AND o.order_no = #{orderNo}
            """)
    SubscriptionOrderRow findOrder(@Param("tenantId") long tenantId, @Param("orderNo") String orderNo);

    @Insert("""
            INSERT INTO subscription_order
                (order_no, tenant_id, user_id, plan_id, amount_cents, currency, status, payment_provider, created_at)
            VALUES
                (#{orderNo}, #{tenantId}, #{userId}, #{planId}, #{amountCents}, #{currency}, 'PENDING', 'DEMO', #{createdAt})
            """)
    int insertOrder(@Param("orderNo") String orderNo,
                    @Param("tenantId") long tenantId,
                    @Param("userId") long userId,
                    @Param("planId") long planId,
                    @Param("amountCents") int amountCents,
                    @Param("currency") String currency,
                    @Param("createdAt") OffsetDateTime createdAt);

    @Update("""
            UPDATE subscription_order
            SET status = 'PAID', paid_at = #{paidAt}
            WHERE tenant_id = #{tenantId} AND order_no = #{orderNo} AND status = 'PENDING'
            """)
    int markOrderPaid(@Param("tenantId") long tenantId,
                      @Param("orderNo") String orderNo,
                      @Param("paidAt") OffsetDateTime paidAt);

    @Update("""
            UPDATE tenant_subscription
            SET plan_id = #{planId}, quota_override = NULL, status = 'ACTIVE',
                starts_at = #{startsAt}, ends_at = #{endsAt}
            WHERE tenant_id = #{tenantId}
            """)
    int updateTenantSubscription(@Param("tenantId") long tenantId,
                                 @Param("planId") long planId,
                                 @Param("startsAt") OffsetDateTime startsAt,
                                 @Param("endsAt") OffsetDateTime endsAt);

    @Insert("""
            INSERT INTO tenant_subscription
                (tenant_id, plan_id, starts_at, ends_at, used_calc_count, status)
            VALUES
                (#{tenantId}, #{planId}, #{startsAt}, #{endsAt}, 0, 'ACTIVE')
            """)
    int insertTenantSubscription(@Param("tenantId") long tenantId,
                                 @Param("planId") long planId,
                                 @Param("startsAt") OffsetDateTime startsAt,
                                 @Param("endsAt") OffsetDateTime endsAt);
}
