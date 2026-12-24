package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.NotificationEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface NotificationMapper extends BaseMapper<NotificationEntity> {

    @Select("""
            SELECT COUNT(*)
            FROM notification
            WHERE tenant_id = #{tenantId} AND user_id = #{userId}
            """)
    long countByUser(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Select("""
            SELECT COUNT(*)
            FROM notification
            WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
            """)
    long countUnreadByUser(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Select("""
            SELECT *
            FROM notification
            WHERE tenant_id = #{tenantId} AND user_id = #{userId}
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<NotificationEntity> findPage(@Param("tenantId") long tenantId,
                                      @Param("userId") long userId,
                                      @Param("limit") int limit,
                                      @Param("offset") long offset);

    @Select("""
            SELECT *
            FROM notification
            WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<NotificationEntity> findUnreadPage(@Param("tenantId") long tenantId,
                                            @Param("userId") long userId,
                                            @Param("limit") int limit,
                                            @Param("offset") long offset);

    @Select("""
            SELECT COUNT(*)
            FROM notification
            WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
            """)
    long countUnread(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Update("""
            UPDATE notification
            SET read_at = #{readAt}
            WHERE id = #{id} AND tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
            """)
    int markRead(@Param("id") long id,
                 @Param("tenantId") long tenantId,
                 @Param("userId") long userId,
                 @Param("readAt") OffsetDateTime readAt);

    @Update("""
            UPDATE notification
            SET read_at = #{readAt}
            WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
            """)
    int markAllRead(@Param("tenantId") long tenantId,
                    @Param("userId") long userId,
                    @Param("readAt") OffsetDateTime readAt);
}
