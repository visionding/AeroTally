package com.aerotally.iam.domain.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * Platform administrator account queries for the admin console.
 */
@Mapper
public interface PlatformUserMapper {

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM user_account u
            WHERE u.is_platform_admin = TRUE
            <if test="q != null">AND (LOWER(u.email) LIKE CONCAT('%', #{q}, '%') OR LOWER(u.display_name) LIKE CONCAT('%', #{q}, '%'))</if>
            <if test="status != null">AND u.status = #{status}</if>
            </script>
            """)
    long countPlatformUsers(@Param("q") String q, @Param("status") String status);

    @Select("""
            <script>
            SELECT u.id, u.email, u.display_name, u.status, u.created_at
            FROM user_account u
            WHERE u.is_platform_admin = TRUE
            <if test="q != null">AND (LOWER(u.email) LIKE CONCAT('%', #{q}, '%') OR LOWER(u.display_name) LIKE CONCAT('%', #{q}, '%'))</if>
            <if test="status != null">AND u.status = #{status}</if>
            ORDER BY u.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<PlatformUserRow> findPlatformUsers(@Param("q") String q,
                                            @Param("status") String status,
                                            @Param("limit") int limit,
                                            @Param("offset") long offset);
}
