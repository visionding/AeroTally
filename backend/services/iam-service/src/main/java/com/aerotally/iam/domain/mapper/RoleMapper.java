package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface RoleMapper {

    @Select("""
            SELECT id, code, name, scope
            FROM role
            WHERE scope = #{scope}
            ORDER BY id
            """)
    List<RoleRow> findByScope(@Param("scope") String scope);

    @Select("""
            SELECT id
            FROM role
            WHERE code = #{code} AND scope = 'TENANT'
            """)
    Long findTenantRoleIdByCode(@Param("code") String code);
}
