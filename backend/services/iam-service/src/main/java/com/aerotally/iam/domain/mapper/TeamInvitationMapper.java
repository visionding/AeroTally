package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.TeamInvitationEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface TeamInvitationMapper extends BaseMapper<TeamInvitationEntity> {

    @Select("""
            SELECT i.id,
                   i.tenant_id,
                   i.email,
                   i.display_name,
                   i.role_id,
                   r.code AS role_code,
                   r.name AS role_name,
                   i.status,
                   i.expires_at,
                   i.accepted_at,
                   i.created_at
            FROM team_invitation i
            JOIN role r ON r.id = i.role_id
            WHERE i.tenant_id = #{tenantId}
            ORDER BY i.created_at DESC, i.id DESC
            """)
    List<TeamInvitationView> findViewsByTenant(@Param("tenantId") long tenantId);

    @Select("""
            SELECT i.id,
                   i.tenant_id,
                   i.email,
                   i.display_name,
                   i.role_id,
                   r.code AS role_code,
                   r.name AS role_name,
                   i.status,
                   i.expires_at,
                   i.accepted_at,
                   i.created_at
            FROM team_invitation i
            JOIN role r ON r.id = i.role_id
            WHERE i.tenant_id = #{tenantId}
              AND i.id = #{id}
            """)
    TeamInvitationView findViewById(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("""
            SELECT code
            FROM tenant
            WHERE id = #{tenantId}
            """)
    String findTenantCode(@Param("tenantId") long tenantId);

    @Select("""
            SELECT name
            FROM tenant
            WHERE id = #{tenantId}
            """)
    String findTenantName(@Param("tenantId") long tenantId);

    @Update("""
            UPDATE team_invitation
            SET status = 'REVOKED'
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND status = 'PENDING'
              AND expires_at > #{now}
            """)
    int revokeIfPendingAndUnexpired(@Param("id") long id,
                                    @Param("tenantId") long tenantId,
                                    @Param("now") OffsetDateTime now);

    @Update("""
            UPDATE team_invitation
            SET status = 'ACCEPTED', accepted_at = #{now}
            WHERE id = #{id}
              AND status = 'PENDING'
              AND expires_at > #{now}
            """)
    int acceptIfPendingAndUnexpired(@Param("id") long id, @Param("now") OffsetDateTime now);

    @Update("""
            UPDATE team_invitation
            SET status = 'EXPIRED'
            WHERE id = #{id}
              AND status = 'PENDING'
              AND expires_at <= #{now}
            """)
    int expireIfPendingPastDue(@Param("id") long id, @Param("now") OffsetDateTime now);
}
