package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.RefreshToken;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;

@Mapper
public interface RefreshTokenMapper extends BaseMapper<RefreshToken> {

    @Update("""
            UPDATE refresh_token
               SET revoked_at = #{now},
                   replaced_by_hash = #{replacedByHash}
             WHERE id = #{id}
               AND revoked_at IS NULL
            """)
    int markRotated(@Param("id") long id,
                    @Param("now") OffsetDateTime now,
                    @Param("replacedByHash") String replacedByHash);

    @Update("""
            UPDATE refresh_token
               SET revoked_at = #{now}
             WHERE family_id = #{familyId}
               AND revoked_at IS NULL
            """)
    int revokeFamily(@Param("familyId") String familyId, @Param("now") OffsetDateTime now);

    @Update("""
            UPDATE refresh_token
               SET revoked_at = #{now}
             WHERE membership_id = #{membershipId}
               AND revoked_at IS NULL
            """)
    int revokeByMembership(@Param("membershipId") long membershipId, @Param("now") OffsetDateTime now);

    @Update("""
            UPDATE refresh_token
               SET revoked_at = #{now}
             WHERE tenant_id = #{tenantId}
               AND revoked_at IS NULL
            """)
    int revokeByTenant(@Param("tenantId") long tenantId, @Param("now") OffsetDateTime now);

    @Update("""
            UPDATE refresh_token
               SET revoked_at = #{now}
             WHERE user_id = #{userId}
               AND revoked_at IS NULL
            """)
    int revokeByUser(@Param("userId") long userId, @Param("now") OffsetDateTime now);
}
