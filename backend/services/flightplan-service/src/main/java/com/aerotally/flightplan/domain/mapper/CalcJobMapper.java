package com.aerotally.flightplan.domain.mapper;

import com.aerotally.flightplan.domain.entity.CalcJobEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface CalcJobMapper extends BaseMapper<CalcJobEntity> {

    @Update("UPDATE calc_job SET status = 'RUNNING', started_at = #{startedAt} "
            + "WHERE id = #{id} AND status = 'QUEUED'")
    int claim(@Param("id") long id, @Param("startedAt") Instant startedAt);

    @Update("UPDATE calc_job SET status = 'SUCCEEDED', plan_id = #{planId}, plan_public_id = #{planPublicId}, "
            + "finished_at = #{finishedAt}, duration_ms = #{durationMs}, error_code = NULL, error_message = NULL "
            + "WHERE id = #{id} AND status = 'RUNNING'")
    int markSucceeded(@Param("id") long id,
                      @Param("planId") long planId,
                      @Param("planPublicId") String planPublicId,
                      @Param("finishedAt") Instant finishedAt,
                      @Param("durationMs") long durationMs);

    @Update("UPDATE calc_job SET status = 'FAILED', error_code = #{errorCode}, error_message = #{errorMessage}, "
            + "finished_at = #{finishedAt}, duration_ms = #{durationMs} WHERE id = #{id} AND status = 'RUNNING'")
    int markFailed(@Param("id") long id,
                   @Param("errorCode") String errorCode,
                   @Param("errorMessage") String errorMessage,
                   @Param("finishedAt") Instant finishedAt,
                   @Param("durationMs") long durationMs);
}
