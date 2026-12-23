package com.aerotally.flightplan.domain.mapper;

import com.aerotally.flightplan.domain.entity.FlightPlanSnapshotEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FlightPlanSnapshotMapper extends BaseMapper<FlightPlanSnapshotEntity> {
}
