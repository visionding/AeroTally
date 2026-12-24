package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.TenantMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface TenantMemberMapper extends BaseMapper<TenantMember> {

    @Select("""
            SELECT m.id AS membership_id,
                   m.tenant_id,
                   t.code AS tenant_code,
                   t.name AS tenant_name,
                   t.status AS tenant_status,
                   m.role_id,
                   r.code AS role_code,
                   r.name AS role_name
            FROM tenant_member m
            JOIN tenant t ON t.id = m.tenant_id
            JOIN role r ON r.id = m.role_id
            WHERE m.user_id = #{userId}
              AND m.status = 'ACTIVE'
            ORDER BY m.id
            """)
    List<MembershipView> findActiveMemberships(@Param("userId") long userId);

    @Select("""
            SELECT m.id AS membership_id,
                   m.tenant_id,
                   t.code AS tenant_code,
                   t.name AS tenant_name,
                   t.status AS tenant_status,
                   m.role_id,
                   r.code AS role_code,
                   r.name AS role_name
            FROM tenant_member m
            JOIN tenant t ON t.id = m.tenant_id
            JOIN role r ON r.id = m.role_id
            WHERE m.user_id = #{userId}
              AND m.tenant_id = #{tenantId}
              AND m.status = 'ACTIVE'
            """)
    MembershipView findActiveMembership(@Param("userId") long userId, @Param("tenantId") long tenantId);

    @Select("""
            SELECT m.id AS membership_id,
                   m.user_id,
                   u.email,
                   u.display_name,
                   m.role_id,
                   r.code AS role_code,
                   r.name AS role_name,
                   m.status,
                   m.created_at
            FROM tenant_member m
            JOIN user_account u ON u.id = m.user_id
            JOIN role r ON r.id = m.role_id
            WHERE m.tenant_id = #{tenantId}
            ORDER BY m.id
            """)
    List<TeamMemberView> findMembersByTenant(@Param("tenantId") long tenantId);

    @Select("""
            SELECT m.id AS membership_id,
                   m.user_id,
                   u.email,
                   u.display_name,
                   m.role_id,
                   r.code AS role_code,
                   r.name AS role_name,
                   m.status,
                   m.created_at
            FROM tenant_member m
            JOIN user_account u ON u.id = m.user_id
            JOIN role r ON r.id = m.role_id
            WHERE m.tenant_id = #{tenantId}
              AND m.id = #{membershipId}
            """)
    TeamMemberView findMemberByTenantAndId(@Param("tenantId") long tenantId,
                                           @Param("membershipId") long membershipId);

    @Select("""
            SELECT COUNT(*)
            FROM tenant_member m
            JOIN role r ON r.id = m.role_id
            WHERE m.tenant_id = #{tenantId}
              AND r.code = 'TENANT_ADMIN'
              AND m.status = 'ACTIVE'
              AND m.id <> #{excludeMembershipId}
            """)
    int countOtherActiveTenantAdmins(@Param("tenantId") long tenantId,
                                     @Param("excludeMembershipId") long excludeMembershipId);

    @Update("""
            UPDATE tenant_member
            SET role_id = #{roleId}
            WHERE id = #{id} AND tenant_id = #{tenantId}
            """)
    int updateRole(@Param("id") long id, @Param("tenantId") long tenantId, @Param("roleId") long roleId);

    @Update("""
            UPDATE tenant_member
            SET status = #{status}
            WHERE id = #{id} AND tenant_id = #{tenantId}
            """)
    int updateStatus(@Param("id") long id, @Param("tenantId") long tenantId, @Param("status") String status);

    @Select("""
            SELECT m.user_id
            FROM tenant_member m
            JOIN user_account u ON u.id = m.user_id
            WHERE m.tenant_id = #{tenantId}
              AND m.status = 'ACTIVE'
              AND u.status = 'ACTIVE'
            ORDER BY m.user_id
            """)
    List<Long> findActiveUserIdsByTenant(@Param("tenantId") long tenantId);
}
