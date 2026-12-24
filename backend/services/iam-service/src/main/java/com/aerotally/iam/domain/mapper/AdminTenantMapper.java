package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Platform-admin queries across tenants and their subscriptions.
 */
@Mapper
public interface AdminTenantMapper {

    String SELECT_COLUMNS = """
            SELECT t.id,
                   t.code,
                   t.name,
                   t.status,
                   t.created_at,
                   p.code AS plan_code,
                   p.name AS plan_name,
                   COALESCE(ts.quota_override, p.calc_quota) AS calc_quota,
                   COALESCE(ts.used_calc_count, 0) AS used_calc_count,
                   ts.quota_override AS quota_override,
                   ts.starts_at AS starts_at,
                   ts.ends_at AS ends_at,
                   (SELECT COUNT(*) FROM tenant_member m WHERE m.tenant_id = t.id) AS member_count
            FROM tenant t
            LEFT JOIN tenant_subscription ts ON ts.tenant_id = t.id
            LEFT JOIN subscription_plan p ON p.id = ts.plan_id
            """;

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM tenant t
            LEFT JOIN tenant_subscription ts ON ts.tenant_id = t.id
            LEFT JOIN subscription_plan p ON p.id = ts.plan_id
            <where>
              <if test="q != null">AND (LOWER(t.code) LIKE CONCAT('%', #{q}, '%') OR LOWER(t.name) LIKE CONCAT('%', #{q}, '%'))</if>
              <if test="status != null">AND t.status = #{status}</if>
              <if test="planCode != null">AND p.code = #{planCode}</if>
            </where>
            </script>
            """)
    long countTenants(@Param("q") String q,
                      @Param("status") String status,
                      @Param("planCode") String planCode);

    @Select("<script>" + SELECT_COLUMNS + """
            <where>
              <if test="q != null">AND (LOWER(t.code) LIKE CONCAT('%', #{q}, '%') OR LOWER(t.name) LIKE CONCAT('%', #{q}, '%'))</if>
              <if test="status != null">AND t.status = #{status}</if>
              <if test="planCode != null">AND p.code = #{planCode}</if>
            </where>
            ORDER BY t.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AdminTenantRow> findTenants(@Param("q") String q,
                                     @Param("status") String status,
                                     @Param("planCode") String planCode,
                                     @Param("limit") int limit,
                                     @Param("offset") long offset);

    @Select(SELECT_COLUMNS + " WHERE t.id = #{id}")
    AdminTenantRow findTenantById(@Param("id") long id);

    @Select("SELECT COUNT(*) FROM tenant WHERE code = #{code}")
    long countTenantByCode(@Param("code") String code);

    @Insert("""
            INSERT INTO tenant (code, name, status)
            VALUES (#{row.code}, #{row.name}, #{row.status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertTenant(@Param("row") AdminTenantRow row);

    @Update("""
            UPDATE tenant
            SET name = #{name}, status = #{status}
            WHERE id = #{id}
            """)
    int updateTenant(@Param("id") long id, @Param("name") String name, @Param("status") String status);

    @Select("SELECT COUNT(*) FROM tenant_subscription WHERE tenant_id = #{tenantId}")
    int countTenantSubscription(@Param("tenantId") long tenantId);

    @Insert("""
            INSERT INTO tenant_subscription
                (tenant_id, plan_id, starts_at, ends_at, used_calc_count, status, quota_override)
            VALUES
                (#{tenantId}, #{planId}, #{startsAt}, #{endsAt}, 0, 'ACTIVE', #{quotaOverride})
            """)
    int insertTenantSubscription(@Param("tenantId") long tenantId,
                                 @Param("planId") long planId,
                                 @Param("startsAt") OffsetDateTime startsAt,
                                 @Param("endsAt") OffsetDateTime endsAt,
                                 @Param("quotaOverride") Integer quotaOverride);

    @Update("""
            UPDATE tenant_subscription
            SET plan_id = #{planId},
                quota_override = #{quotaOverride},
                ends_at = #{endsAt},
                status = 'ACTIVE'
            WHERE tenant_id = #{tenantId}
            """)
    int updateTenantSubscription(@Param("tenantId") long tenantId,
                                 @Param("planId") long planId,
                                 @Param("quotaOverride") Integer quotaOverride,
                                 @Param("endsAt") OffsetDateTime endsAt);
}
