package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.TenantMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
