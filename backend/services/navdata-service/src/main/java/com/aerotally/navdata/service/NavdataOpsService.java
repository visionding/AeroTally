package com.aerotally.navdata.service;

import com.aerotally.navdata.domain.entity.NavdataCycleEntity;
import com.aerotally.navdata.domain.mapper.AircraftTypeEntityMapper;
import com.aerotally.navdata.domain.mapper.AirportEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwayEntityMapper;
import com.aerotally.navdata.domain.mapper.FuelPolicyEntityMapper;
import com.aerotally.navdata.domain.mapper.NavdataCycleEntityMapper;
import com.aerotally.navdata.domain.mapper.RunwayEntityMapper;
import com.aerotally.navdata.domain.mapper.WaypointEntityMapper;
import com.aerotally.navdata.generated.model.OpsCycle;
import com.aerotally.navdata.generated.model.OpsCycleCounts;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Operational snapshot of the active AIRAC cycle and reference-data volumes for the IAM monitor BFF.
 */
@Service
public class NavdataOpsService {

    private final NavdataCycleEntityMapper cycleMapper;
    private final AirportEntityMapper airportMapper;
    private final RunwayEntityMapper runwayMapper;
    private final WaypointEntityMapper waypointMapper;
    private final AirwayEntityMapper airwayMapper;
    private final AircraftTypeEntityMapper aircraftTypeMapper;
    private final FuelPolicyEntityMapper fuelPolicyMapper;

    public NavdataOpsService(NavdataCycleEntityMapper cycleMapper,
                             AirportEntityMapper airportMapper,
                             RunwayEntityMapper runwayMapper,
                             WaypointEntityMapper waypointMapper,
                             AirwayEntityMapper airwayMapper,
                             AircraftTypeEntityMapper aircraftTypeMapper,
                             FuelPolicyEntityMapper fuelPolicyMapper) {
        this.cycleMapper = cycleMapper;
        this.airportMapper = airportMapper;
        this.runwayMapper = runwayMapper;
        this.waypointMapper = waypointMapper;
        this.airwayMapper = airwayMapper;
        this.aircraftTypeMapper = aircraftTypeMapper;
        this.fuelPolicyMapper = fuelPolicyMapper;
    }

    public OpsCycle getOpsCycle() {
        List<NavdataCycleEntity> cycles = cycleMapper.selectList(
                new QueryWrapper<NavdataCycleEntity>().eq("status", "ACTIVE").orderByDesc("effective_from"));
        OpsCycleCounts counts = new OpsCycleCounts()
                .airports(toInt(airportMapper.selectCount(null)))
                .runways(toInt(runwayMapper.selectCount(null)))
                .waypoints(toInt(waypointMapper.selectCount(null)))
                .airways(toInt(airwayMapper.selectCount(null)))
                .aircraftTypes(toInt(aircraftTypeMapper.selectCount(null)))
                .fuelPolicies(toInt(fuelPolicyMapper.selectCount(null)));
        OpsCycle ops = new OpsCycle()
                .counts(counts)
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        if (!cycles.isEmpty()) {
            NavdataCycleEntity cycle = cycles.get(0);
            ops.airacCode(cycle.getAiracCode())
                    .effectiveFrom(cycle.getEffectiveFrom())
                    .effectiveTo(cycle.getEffectiveTo())
                    .status(cycle.getStatus())
                    .publishedAt(cycle.getPublishedAt());
        }
        return ops;
    }

    private static int toInt(Long value) {
        return value == null ? 0 : value > Integer.MAX_VALUE ? Integer.MAX_VALUE : value.intValue();
    }
}
