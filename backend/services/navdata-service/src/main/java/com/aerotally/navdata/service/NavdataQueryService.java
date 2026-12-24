package com.aerotally.navdata.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.navdata.domain.entity.AircraftTypeEntity;
import com.aerotally.navdata.domain.entity.AirportEntity;
import com.aerotally.navdata.domain.entity.AirwayEntity;
import com.aerotally.navdata.domain.entity.AirwaySegmentEntity;
import com.aerotally.navdata.domain.entity.FuelPolicyEntity;
import com.aerotally.navdata.domain.entity.NavdataCycleEntity;
import com.aerotally.navdata.domain.entity.RunwayEntity;
import com.aerotally.navdata.domain.entity.WaypointEntity;
import com.aerotally.navdata.domain.mapper.AircraftTypeEntityMapper;
import com.aerotally.navdata.domain.mapper.AirportEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwayEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwaySegmentEntityMapper;
import com.aerotally.navdata.domain.mapper.FuelPolicyEntityMapper;
import com.aerotally.navdata.domain.mapper.NavdataCycleEntityMapper;
import com.aerotally.navdata.domain.mapper.RunwayEntityMapper;
import com.aerotally.navdata.domain.mapper.WaypointEntityMapper;
import com.aerotally.navdata.generated.model.AircraftType;
import com.aerotally.navdata.generated.model.AircraftTypeList;
import com.aerotally.navdata.generated.model.AirportDetail;
import com.aerotally.navdata.generated.model.AirportPage;
import com.aerotally.navdata.generated.model.AirportSummary;
import com.aerotally.navdata.generated.model.Airway;
import com.aerotally.navdata.generated.model.AirwayDetail;
import com.aerotally.navdata.generated.model.AirwayPage;
import com.aerotally.navdata.generated.model.AirwaySegment;
import com.aerotally.navdata.generated.model.AirwaySummary;
import com.aerotally.navdata.generated.model.CalcContext;
import com.aerotally.navdata.generated.model.CalcContextRequest;
import com.aerotally.navdata.generated.model.FuelPolicy;
import com.aerotally.navdata.generated.model.FuelPolicyList;
import com.aerotally.navdata.generated.model.NavdataCycle;
import com.aerotally.navdata.generated.model.RoutePoint;
import com.aerotally.navdata.generated.model.Runway;
import com.aerotally.navdata.generated.model.Waypoint;
import com.aerotally.navdata.generated.model.WaypointPage;
import com.aerotally.common.core.error.FieldIssue;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only navdata queries and the internal calculation context lookup.
 * All tables are global reference data (no tenant_id).
 */
@Service
public class NavdataQueryService {

    private static final int DEFAULT_TAXI_MIN = 15;

    private final AirportEntityMapper airportMapper;
    private final RunwayEntityMapper runwayMapper;
    private final AircraftTypeEntityMapper aircraftTypeMapper;
    private final FuelPolicyEntityMapper fuelPolicyMapper;
    private final WaypointEntityMapper waypointMapper;
    private final AirwayEntityMapper airwayMapper;
    private final AirwaySegmentEntityMapper airwaySegmentMapper;
    private final NavdataCycleEntityMapper cycleMapper;
    private final ObjectMapper objectMapper;

    public NavdataQueryService(AirportEntityMapper airportMapper,
                               RunwayEntityMapper runwayMapper,
                               AircraftTypeEntityMapper aircraftTypeMapper,
                               FuelPolicyEntityMapper fuelPolicyMapper,
                               WaypointEntityMapper waypointMapper,
                               AirwayEntityMapper airwayMapper,
                               AirwaySegmentEntityMapper airwaySegmentMapper,
                               NavdataCycleEntityMapper cycleMapper,
                               ObjectMapper objectMapper) {
        this.airportMapper = airportMapper;
        this.runwayMapper = runwayMapper;
        this.aircraftTypeMapper = aircraftTypeMapper;
        this.fuelPolicyMapper = fuelPolicyMapper;
        this.waypointMapper = waypointMapper;
        this.airwayMapper = airwayMapper;
        this.airwaySegmentMapper = airwaySegmentMapper;
        this.cycleMapper = cycleMapper;
        this.objectMapper = objectMapper;
    }

    public AirportPage listAirports(String q, Integer page, Integer size) {
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        validatePaging(pageNo, pageSize);

        QueryWrapper<AirportEntity> query = new QueryWrapper<>();
        query.eq("status", "ACTIVE");
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            query.apply("(LOWER(icao) LIKE {0} OR LOWER(COALESCE(iata, '')) LIKE {0} OR LOWER(name) LIKE {0} OR LOWER(city) LIKE {0})", like);
        }
        query.orderByAsc("icao");
        List<AirportEntity> all = airportMapper.selectList(query);
        long offset = (long) (pageNo - 1) * pageSize;
        int from = (int) Math.min(offset, all.size());
        int to = (int) Math.min((long) from + pageSize, all.size());

        AirportPage result = new AirportPage();
        result.setItems(all.subList(from, to).stream().map(this::toSummary).toList());
        result.setPage(pageNo);
        result.setSize(pageSize);
        result.setTotal((long) all.size());
        return result;
    }

    public AirportDetail getAirport(String icao) {
        if (icao == null || !icao.matches("^[A-Z]{4}$")) {
            throw ApiException.validation("icao", "机场 ICAO 必须为 4 位大写字母");
        }
        AirportEntity airport = airportMapper.selectOne(
                new LambdaQueryWrapper<AirportEntity>().eq(AirportEntity::getIcao, icao));
        if (airport == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "机场不存在");
        }
        return toDetail(airport, runwaysFor(List.of(airport.getId())).getOrDefault(airport.getId(), List.of()));
    }

    public AirwayPage listAirways(String q, Integer page, Integer size) {
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        validatePaging(pageNo, pageSize);

        QueryWrapper<AirwayEntity> query = new QueryWrapper<>();
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toUpperCase(Locale.ROOT) + "%";
            query.apply("UPPER(designator) LIKE {0}", like);
        }
        query.orderByAsc("designator");
        List<AirwayEntity> all = airwayMapper.selectList(query);
        long offset = (long) (pageNo - 1) * pageSize;
        int from = (int) Math.min(offset, all.size());
        int to = (int) Math.min((long) from + pageSize, all.size());
        List<AirwayEntity> pageItems = all.subList(from, to);
        Map<Long, Long> segmentCounts = segmentCountsFor(
                pageItems.stream().map(AirwayEntity::getId).toList());

        AirwayPage result = new AirwayPage();
        result.setItems(pageItems.stream()
                .map(entity -> toAirwaySummary(entity, segmentCounts.getOrDefault(entity.getId(), 0L)))
                .toList());
        result.setPage(pageNo);
        result.setSize(pageSize);
        result.setTotal((long) all.size());
        return result;
    }

    public AirwayDetail getAirway(String publicId) {
        long airwayId;
        try {
            airwayId = PublicId.decode("aw", publicId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("id", "航路标识格式无效");
        }
        AirwayEntity entity = airwayMapper.selectById(airwayId);
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "航路不存在");
        }
        List<AirwaySegment> segments = airwaySegmentMapper.selectList(
                        new LambdaQueryWrapper<AirwaySegmentEntity>()
                                .eq(AirwaySegmentEntity::getAirwayId, airwayId)
                                .orderByAsc(AirwaySegmentEntity::getSeq))
                .stream().map(this::toAirwaySegment).toList();
        AirwayDetail detail = new AirwayDetail();
        detail.setId(PublicId.encode("aw", entity.getId()));
        detail.setDesignator(entity.getDesignator());
        detail.setType(entity.getType());
        detail.setLowerFt(entity.getLowerFt());
        detail.setUpperFt(entity.getUpperFt());
        detail.setSegments(segments);
        return detail;
    }

    public WaypointPage listWaypoints(String q, Integer page, Integer size) {
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        validatePaging(pageNo, pageSize);

        QueryWrapper<WaypointEntity> query = new QueryWrapper<>();
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            query.apply("(LOWER(ident) LIKE {0} OR LOWER(COALESCE(region, '')) LIKE {0} OR LOWER(type) LIKE {0})",
                    like);
        }
        query.orderByAsc("ident");
        List<WaypointEntity> all = waypointMapper.selectList(query);
        long offset = (long) (pageNo - 1) * pageSize;
        int from = (int) Math.min(offset, all.size());
        int to = (int) Math.min((long) from + pageSize, all.size());

        WaypointPage result = new WaypointPage();
        result.setItems(all.subList(from, to).stream().map(this::toWaypoint).toList());
        result.setPage(pageNo);
        result.setSize(pageSize);
        result.setTotal((long) all.size());
        return result;
    }

    private Map<Long, Long> segmentCountsFor(List<Long> airwayIds) {
        if (airwayIds == null || airwayIds.isEmpty()) {
            return Map.of();
        }
        return airwaySegmentMapper.selectList(new LambdaQueryWrapper<AirwaySegmentEntity>()
                        .in(AirwaySegmentEntity::getAirwayId, airwayIds))
                .stream()
                .collect(Collectors.groupingBy(AirwaySegmentEntity::getAirwayId, Collectors.counting()));
    }

    private AirwaySummary toAirwaySummary(AirwayEntity entity, long segmentCount) {
        AirwaySummary summary = new AirwaySummary();
        summary.setId(PublicId.encode("aw", entity.getId()));
        summary.setDesignator(entity.getDesignator());
        summary.setType(entity.getType());
        summary.setLowerFt(entity.getLowerFt());
        summary.setUpperFt(entity.getUpperFt());
        summary.setSegmentCount((int) segmentCount);
        return summary;
    }

    private Waypoint toWaypoint(WaypointEntity entity) {
        Waypoint waypoint = new Waypoint();
        waypoint.setIdent(entity.getIdent());
        waypoint.setLat(entity.getLat());
        waypoint.setLon(entity.getLon());
        waypoint.setType(entity.getType());
        if (entity.getRegion() != null) {
            waypoint.setRegion(entity.getRegion());
        }
        return waypoint;
    }

    public AircraftTypeList listAircraftTypes() {
        List<AircraftType> items = aircraftTypeMapper.selectList(
                        new QueryWrapper<AircraftTypeEntity>().orderByAsc("id"))
                .stream().map(this::toAircraftType).toList();
        AircraftTypeList result = new AircraftTypeList();
        result.setItems(items);
        return result;
    }

    public FuelPolicyList listFuelPolicies() {
        List<FuelPolicy> items = fuelPolicyMapper.selectList(
                        new QueryWrapper<FuelPolicyEntity>().orderByAsc("id"))
                .stream().map(this::toFuelPolicy).toList();
        FuelPolicyList result = new FuelPolicyList();
        result.setItems(items);
        return result;
    }

    public AircraftType getAircraftType(String id) {
        AircraftTypeEntity entity = aircraftTypeMapper.selectById(id);
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "机型模板不存在");
        }
        return toAircraftType(entity);
    }

    public FuelPolicy getFuelPolicy(String id) {
        FuelPolicyEntity entity = fuelPolicyMapper.selectById(id);
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "燃油政策模板不存在");
        }
        return toFuelPolicy(entity);
    }

    public NavdataCycle getActiveCycle() {
        List<NavdataCycleEntity> cycles = cycleMapper.selectList(
                new QueryWrapper<NavdataCycleEntity>().eq("status", "ACTIVE").orderByDesc("effective_from"));
        if (cycles.isEmpty()) {
            throw new ApiException(ErrorCode.NOT_FOUND, "当前没有生效的 AIRAC 周期");
        }
        NavdataCycleEntity entity = cycles.get(0);
        NavdataCycle cycle = new NavdataCycle();
        cycle.setAiracCode(entity.getAiracCode());
        cycle.setEffectiveFrom(entity.getEffectiveFrom());
        cycle.setEffectiveTo(entity.getEffectiveTo());
        cycle.setStatus(entity.getStatus());
        cycle.setPublishedAt(entity.getPublishedAt());
        return cycle;
    }

    public CalcContext getCalcContext(CalcContextRequest request) {
        if (request == null) {
            throw ApiException.validation("request", "请求体不能为空");
        }
        String originIcao = requireIcao(request.getOrigin(), "origin");
        String destinationIcao = requireIcao(request.getDestination(), "destination");
        if (originIcao.equals(destinationIcao)) {
            throw ApiException.validation("destination", "起降机场不能相同");
        }

        List<AirportData> airportData = loadActiveAirports();
        Map<String, AirportDetail> airports = airportData.stream()
                .map(data -> toDetail(data.entity(), data.runways()))
                .collect(Collectors.toMap(AirportDetail::getIcao, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        if (!airports.containsKey(originIcao)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "起飞机场不存在");
        }
        if (!airports.containsKey(destinationIcao)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "降落机场不存在");
        }

        String aircraftCode = request.getAircraftType() == null
                ? "" : request.getAircraftType().trim().toUpperCase(Locale.ROOT);
        AircraftTypeEntity aircraftEntity = aircraftTypeMapper.selectOne(
                new LambdaQueryWrapper<AircraftTypeEntity>().eq(AircraftTypeEntity::getIcaoCode, aircraftCode));
        if (aircraftEntity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "机型不存在");
        }
        String fuelPolicyId = request.getFuelPolicyId() == null ? "" : request.getFuelPolicyId().trim();
        FuelPolicyEntity fuelPolicyEntity = fuelPolicyMapper.selectById(fuelPolicyId);
        if (fuelPolicyEntity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "燃油政策不存在");
        }

        List<String> tokens = request.getRouteTokens() == null
                ? List.of()
                : request.getRouteTokens().stream()
                .filter(token -> token != null && !token.isBlank())
                .map(token -> token.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        Set<String> tokenSet = new LinkedHashSet<>(tokens);

        Map<String, RoutePoint> routePoints = new LinkedHashMap<>();
        for (String token : tokens) {
            AirportDetail airport = airports.get(token);
            if (airport != null) {
                routePoints.put(token, routePoint(token, RoutePoint.TypeEnum.AIRPORT, airport.getLat(), airport.getLon()));
            }
        }
        if (!tokenSet.isEmpty()) {
            List<WaypointEntity> waypoints = waypointMapper.selectList(
                    new LambdaQueryWrapper<WaypointEntity>().in(WaypointEntity::getIdent, tokenSet));
            Map<String, WaypointEntity> waypointByIdent = waypoints.stream()
                    .collect(Collectors.toMap(WaypointEntity::getIdent, Function.identity()));
            for (String token : tokens) {
                WaypointEntity waypoint = waypointByIdent.get(token);
                if (waypoint != null && !routePoints.containsKey(token)) {
                    routePoints.put(token, routePoint(token, RoutePoint.TypeEnum.WAYPOINT, waypoint.getLat(), waypoint.getLon()));
                }
            }
        }

        List<Airway> airways = new ArrayList<>();
        if (!tokenSet.isEmpty()) {
            List<AirwayEntity> airwayEntities = airwayMapper.selectList(
                    new LambdaQueryWrapper<AirwayEntity>()
                            .in(AirwayEntity::getDesignator, tokenSet)
                            .orderByAsc(AirwayEntity::getDesignator));
            List<Long> airwayIds = airwayEntities.stream().map(AirwayEntity::getId).toList();
            Map<Long, List<AirwaySegmentEntity>> segmentsByAirway = airwayIds.isEmpty()
                    ? Map.of()
                    : airwaySegmentMapper.selectList(
                            new LambdaQueryWrapper<AirwaySegmentEntity>()
                                    .in(AirwaySegmentEntity::getAirwayId, airwayIds)
                                    .orderByAsc(AirwaySegmentEntity::getAirwayId)
                                    .orderByAsc(AirwaySegmentEntity::getSeq))
                    .stream()
                    .collect(Collectors.groupingBy(AirwaySegmentEntity::getAirwayId,
                            Collectors.collectingAndThen(Collectors.toList(), list -> {
                                list.sort((a, b) -> Integer.compare(a.getSeq(), b.getSeq()));
                                return list;
                            })));
            for (AirwayEntity entity : airwayEntities) {
                Airway airway = new Airway();
                airway.setDesignator(entity.getDesignator());
                airway.setType(entity.getType());
                airway.setLowerFt(entity.getLowerFt());
                airway.setUpperFt(entity.getUpperFt());
                airway.setSegments(segmentsByAirway.getOrDefault(entity.getId(), List.of()).stream()
                        .map(this::toAirwaySegment).toList());
                airways.add(airway);
            }
        }

        CalcContext context = new CalcContext();
        context.setNavdataCycle(activeCycleCode());
        context.setAircraftType(toAircraftType(aircraftEntity));
        context.setFuelPolicy(toFuelPolicy(fuelPolicyEntity));
        context.setAirports(new ArrayList<>(airports.values()));
        context.setRoutePoints(new ArrayList<>(routePoints.values()));
        context.setAirways(airways);
        return context;
    }

    private String activeCycleCode() {
        List<NavdataCycleEntity> cycles = cycleMapper.selectList(
                new QueryWrapper<NavdataCycleEntity>().eq("status", "ACTIVE").orderByDesc("effective_from"));
        return cycles.isEmpty() ? "UNKNOWN" : cycles.get(0).getAiracCode();
    }

    private List<AirportData> loadActiveAirports() {
        List<AirportEntity> airports = airportMapper.selectList(
                new QueryWrapper<AirportEntity>().eq("status", "ACTIVE").orderByAsc("icao"));
        if (airports.isEmpty()) {
            return List.of();
        }
        List<Long> ids = airports.stream().map(AirportEntity::getId).toList();
        Map<Long, List<RunwayEntity>> runways = runwaysFor(ids);
        return airports.stream()
                .map(airport -> new AirportData(airport, runways.getOrDefault(airport.getId(), List.of())))
                .toList();
    }

    private Map<Long, List<RunwayEntity>> runwaysFor(List<Long> airportIds) {
        if (airportIds == null || airportIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return runwayMapper.selectList(new LambdaQueryWrapper<RunwayEntity>()
                        .in(RunwayEntity::getAirportId, airportIds)
                        .orderByAsc(RunwayEntity::getAirportId)
                        .orderByAsc(RunwayEntity::getDesignator))
                .stream()
                .collect(Collectors.groupingBy(RunwayEntity::getAirportId,
                        Collectors.mapping(Function.identity(), Collectors.toList())));
    }

    private AirportSummary toSummary(AirportEntity entity) {
        AirportSummary summary = new AirportSummary();
        fillAirportFields(entity, summary::setIcao, summary::setIata, summary::setName, summary::setCity,
                summary::setCountry, summary::setLat, summary::setLon, summary::setElevationFt,
                summary::setTz, summary::setStatus);
        return summary;
    }

    private AirportDetail toDetail(AirportEntity entity, List<RunwayEntity> runways) {
        AirportDetail detail = new AirportDetail();
        fillAirportFields(entity, detail::setIcao, detail::setIata, detail::setName, detail::setCity,
                detail::setCountry, detail::setLat, detail::setLon, detail::setElevationFt,
                detail::setTz, detail::setStatus);
        detail.setRunways(runways.stream().map(this::toRunway).toList());
        return detail;
    }

    private void fillAirportFields(AirportEntity entity,
                                   java.util.function.Consumer<String> icao,
                                   java.util.function.Consumer<String> iata,
                                   java.util.function.Consumer<String> name,
                                   java.util.function.Consumer<String> city,
                                   java.util.function.Consumer<String> country,
                                   java.util.function.Consumer<BigDecimal> lat,
                                   java.util.function.Consumer<BigDecimal> lon,
                                   java.util.function.Consumer<Integer> elevationFt,
                                   java.util.function.Consumer<String> tz,
                                   java.util.function.Consumer<String> status) {
        icao.accept(entity.getIcao());
        if (entity.getIata() != null) {
            iata.accept(entity.getIata());
        }
        name.accept(entity.getName());
        city.accept(entity.getCity());
        country.accept(entity.getCountry());
        lat.accept(entity.getLat());
        lon.accept(entity.getLon());
        elevationFt.accept(entity.getElevationFt());
        if (entity.getTz() != null) {
            tz.accept(entity.getTz());
        }
        if (entity.getStatus() != null) {
            status.accept(entity.getStatus());
        }
    }

    private Runway toRunway(RunwayEntity entity) {
        Runway runway = new Runway();
        runway.setDesignator(entity.getDesignator());
        runway.setLengthM(entity.getLengthM());
        runway.setHeadingDeg(entity.getHeadingDeg());
        runway.setSurface(entity.getSurface());
        runway.setIls(Boolean.TRUE.equals(entity.getIls()));
        return runway;
    }

    private RoutePoint routePoint(String ident, RoutePoint.TypeEnum type, BigDecimal lat, BigDecimal lon) {
        RoutePoint point = new RoutePoint();
        point.setIdent(ident);
        point.setType(type);
        point.setLat(lat);
        point.setLon(lon);
        return point;
    }

    private AirwaySegment toAirwaySegment(AirwaySegmentEntity entity) {
        AirwaySegment segment = new AirwaySegment();
        segment.setSeq(entity.getSeq());
        segment.setFromIdent(entity.getFromIdent());
        segment.setToIdent(entity.getToIdent());
        segment.setDistanceNm(entity.getDistanceNm());
        segment.setRouteType(entity.getRouteType());
        return segment;
    }

    private AircraftType toAircraftType(AircraftTypeEntity entity) {
        AircraftType type = new AircraftType();
        type.setId(entity.getId());
        type.setIcaoCode(entity.getIcaoCode());
        type.setName(entity.getName());
        type.setCategory(entity.getCategory());
        type.setTasKt(entity.getTasKt());
        type.setFuelFlowKgH(entity.getFuelFlowKgH());
        type.setMtowKg(entity.getMtowKg());
        type.setMlwKg(entity.getMlwKg());
        type.setMzfwKg(entity.getMzfwKg());
        type.setDowKg(entity.getDowKg());
        type.setMaxFuelKg(entity.getMaxFuelKg());
        type.setRunwayLenM(entity.getRunwayLenM());
        return type;
    }

    private FuelPolicy toFuelPolicy(FuelPolicyEntity entity) {
        FuelPolicyParams params;
        try {
            params = objectMapper.readValue(entity.getParams(), FuelPolicyParams.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid fuel policy params: " + entity.getId(), ex);
        }
        FuelPolicy policy = new FuelPolicy();
        policy.setId(entity.getId());
        policy.setName(entity.getName());
        policy.setContingencyPct(params.contingencyPct());
        policy.setFinalReserveMin(params.finalReserveMin());
        policy.setHoldingFlowKgH(params.holdingFlowKgH());
        policy.setTaxiKg(params.taxiKg());
        policy.setTaxiMin(params.taxiMin() == null ? DEFAULT_TAXI_MIN : params.taxiMin());
        policy.setTankeringEnabled(Boolean.TRUE.equals(params.tankeringEnabled()));
        return policy;
    }

    private static String requireIcao(String value, String field) {
        if (value == null || !value.matches("^[A-Z]{4}$")) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                    List.of(new FieldIssue(field, "机场必须为 4 位大写 ICAO 代码")));
        }
        return value;
    }

    private static void validatePaging(int page, int size) {
        if (page < 1) {
            throw ApiException.validation("page", "page 必须 >= 1");
        }
        if (size < 1 || size > 100) {
            throw ApiException.validation("size", "size 必须在 1..100 之间");
        }
    }

    private record AirportData(AirportEntity entity, List<RunwayEntity> runways) {
    }
}
