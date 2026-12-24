package com.aerotally.navdata.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.navdata.domain.entity.AircraftTypeEntity;
import com.aerotally.navdata.domain.entity.AirportEntity;
import com.aerotally.navdata.domain.entity.AirwayEntity;
import com.aerotally.navdata.domain.entity.AirwaySegmentEntity;
import com.aerotally.navdata.domain.entity.FuelPolicyEntity;
import com.aerotally.navdata.domain.entity.RunwayEntity;
import com.aerotally.navdata.domain.entity.WaypointEntity;
import com.aerotally.navdata.domain.mapper.AircraftTypeEntityMapper;
import com.aerotally.navdata.domain.mapper.AirportEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwayEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwaySegmentEntityMapper;
import com.aerotally.navdata.domain.mapper.FuelPolicyEntityMapper;
import com.aerotally.navdata.domain.mapper.RunwayEntityMapper;
import com.aerotally.navdata.domain.mapper.WaypointEntityMapper;
import com.aerotally.navdata.generated.model.AircraftType;
import com.aerotally.navdata.generated.model.AircraftTypeUpsertRequest;
import com.aerotally.navdata.generated.model.AirportDetail;
import com.aerotally.navdata.generated.model.AirportUpsertRequest;
import com.aerotally.navdata.generated.model.AirwayDetail;
import com.aerotally.navdata.generated.model.AirwaySegment;
import com.aerotally.navdata.generated.model.AirwayUpsertRequest;
import com.aerotally.navdata.generated.model.FuelPolicy;
import com.aerotally.navdata.generated.model.FuelPolicyUpsertRequest;
import com.aerotally.navdata.generated.model.Runway;
import com.aerotally.navdata.generated.model.Waypoint;
import com.aerotally.navdata.generated.model.WaypointUpsertRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Administrative writes for global reference data (airports/runways, waypoints, airways/segments).
 */
@Service
public class NavdataAdminService {

    private static final Pattern ICAO = Pattern.compile("^[A-Z]{4}$");
    private static final Pattern IATA = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern WAYPOINT_IDENT = Pattern.compile("^[A-Z0-9]{1,5}$");
    private static final Pattern AIRWAY_DESIGNATOR = Pattern.compile("^[A-Z0-9]{1,8}$");
    private static final Pattern RUNWAY_DESIGNATOR = Pattern.compile("^[0-9A-Z/]{1,8}$");
    private static final Pattern AIRCRAFT_ICAO = Pattern.compile("^[A-Z0-9]{2,8}$");
    private static final long MAX_WEIGHT_KG = 9_999_999_999L;

    private final AirportEntityMapper airportMapper;
    private final RunwayEntityMapper runwayMapper;
    private final WaypointEntityMapper waypointMapper;
    private final AirwayEntityMapper airwayMapper;
    private final AirwaySegmentEntityMapper airwaySegmentMapper;
    private final AircraftTypeEntityMapper aircraftTypeMapper;
    private final FuelPolicyEntityMapper fuelPolicyMapper;
    private final NavdataQueryService queryService;
    private final ObjectMapper objectMapper;

    public NavdataAdminService(AirportEntityMapper airportMapper,
                               RunwayEntityMapper runwayMapper,
                               WaypointEntityMapper waypointMapper,
                               AirwayEntityMapper airwayMapper,
                               AirwaySegmentEntityMapper airwaySegmentMapper,
                               AircraftTypeEntityMapper aircraftTypeMapper,
                               FuelPolicyEntityMapper fuelPolicyMapper,
                               NavdataQueryService queryService,
                               ObjectMapper objectMapper) {
        this.airportMapper = airportMapper;
        this.runwayMapper = runwayMapper;
        this.waypointMapper = waypointMapper;
        this.airwayMapper = airwayMapper;
        this.airwaySegmentMapper = airwaySegmentMapper;
        this.aircraftTypeMapper = aircraftTypeMapper;
        this.fuelPolicyMapper = fuelPolicyMapper;
        this.queryService = queryService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AirportDetail createAirport(AirportUpsertRequest request) {
        AirportInput input = validateAirport(request, true, null);
        if (findAirport(input.icao()) != null) {
            throw new ApiException(ErrorCode.CONFLICT, "机场 ICAO 已存在");
        }
        AirportEntity entity = new AirportEntity();
        entity.setIcao(input.icao());
        entity.setIata(input.iata());
        entity.setName(input.name());
        entity.setCity(input.city());
        entity.setCountry(input.country());
        entity.setLat(input.lat());
        entity.setLon(input.lon());
        entity.setElevationFt(input.elevationFt());
        entity.setTz(input.tz());
        entity.setStatus("ACTIVE");
        airportMapper.insert(entity);
        replaceRunways(entity.getId(), input.runways());
        return queryService.getAirport(input.icao());
    }

    @Transactional
    public AirportDetail updateAirport(String icao, AirportUpsertRequest request) {
        String targetIcao = requireIcao(icao, "icao");
        AirportInput input = validateAirport(request, false, targetIcao);
        AirportEntity existing = findAirport(targetIcao);
        if (existing == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "机场不存在");
        }
        airportMapper.update(null, new LambdaUpdateWrapper<AirportEntity>()
                .eq(AirportEntity::getId, existing.getId())
                .set(AirportEntity::getIata, input.iata())
                .set(AirportEntity::getName, input.name())
                .set(AirportEntity::getCity, input.city())
                .set(AirportEntity::getCountry, input.country())
                .set(AirportEntity::getLat, input.lat())
                .set(AirportEntity::getLon, input.lon())
                .set(AirportEntity::getElevationFt, input.elevationFt())
                .set(AirportEntity::getTz, input.tz())
                .set(AirportEntity::getStatus, "ACTIVE"));
        replaceRunways(existing.getId(), input.runways());
        return queryService.getAirport(targetIcao);
    }

    @Transactional
    public Waypoint createWaypoint(WaypointUpsertRequest request) {
        WaypointInput input = validateWaypoint(request, true, null);
        if (findWaypoint(input.ident()) != null) {
            throw new ApiException(ErrorCode.CONFLICT, "航路点识别码已存在");
        }
        WaypointEntity entity = new WaypointEntity();
        entity.setIdent(input.ident());
        entity.setLat(input.lat());
        entity.setLon(input.lon());
        entity.setType(input.type());
        entity.setRegion(input.region());
        waypointMapper.insert(entity);
        return toWaypoint(input.ident(), input.lat(), input.lon(), input.type(), input.region());
    }

    @Transactional
    public Waypoint updateWaypoint(String ident, WaypointUpsertRequest request) {
        String targetIdent = requireWaypointIdent(ident);
        WaypointInput input = validateWaypoint(request, false, targetIdent);
        WaypointEntity existing = findWaypoint(targetIdent);
        if (existing == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "航路点不存在");
        }
        waypointMapper.update(null, new LambdaUpdateWrapper<WaypointEntity>()
                .eq(WaypointEntity::getId, existing.getId())
                .set(WaypointEntity::getLat, input.lat())
                .set(WaypointEntity::getLon, input.lon())
                .set(WaypointEntity::getType, input.type())
                .set(WaypointEntity::getRegion, input.region()));
        return toWaypoint(targetIdent, input.lat(), input.lon(), input.type(), input.region());
    }

    @Transactional
    public AirwayDetail createAirway(AirwayUpsertRequest request) {
        AirwayInput input = validateAirway(request);
        if (findAirwayByDesignator(input.designator()) != null) {
            throw new ApiException(ErrorCode.CONFLICT, "航路代号已存在");
        }
        AirwayEntity entity = new AirwayEntity();
        entity.setDesignator(input.designator());
        entity.setType(input.type());
        entity.setLowerFt(input.lowerFt());
        entity.setUpperFt(input.upperFt());
        airwayMapper.insert(entity);
        replaceSegments(entity.getId(), input.segments());
        return queryService.getAirway(PublicId.encode("aw", entity.getId()));
    }

    @Transactional
    public AirwayDetail updateAirway(String publicId, AirwayUpsertRequest request) {
        long airwayId;
        try {
            airwayId = PublicId.decode("aw", publicId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("id", "航路标识格式无效");
        }
        AirwayInput input = validateAirway(request);
        AirwayEntity existing = airwayMapper.selectById(airwayId);
        if (existing == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "航路不存在");
        }
        AirwayEntity duplicate = findAirwayByDesignator(input.designator());
        if (duplicate != null && !duplicate.getId().equals(airwayId)) {
            throw new ApiException(ErrorCode.CONFLICT, "航路代号已存在");
        }
        airwayMapper.update(null, new LambdaUpdateWrapper<AirwayEntity>()
                .eq(AirwayEntity::getId, airwayId)
                .set(AirwayEntity::getDesignator, input.designator())
                .set(AirwayEntity::getType, input.type())
                .set(AirwayEntity::getLowerFt, input.lowerFt())
                .set(AirwayEntity::getUpperFt, input.upperFt()));
        replaceSegments(airwayId, input.segments());
        return queryService.getAirway(publicId);
    }

    @Transactional
    public AircraftType createAircraftType(AircraftTypeUpsertRequest request) {
        AircraftTypeInput input = validateAircraftType(request);
        Long existing = aircraftTypeMapper.selectCount(new LambdaQueryWrapper<AircraftTypeEntity>()
                .eq(AircraftTypeEntity::getId, input.icaoCode())
                .or()
                .eq(AircraftTypeEntity::getIcaoCode, input.icaoCode()));
        if (existing != null && existing > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "机型代码已存在");
        }
        AircraftTypeEntity entity = new AircraftTypeEntity();
        entity.setId(input.icaoCode());
        applyAircraftType(entity, input);
        aircraftTypeMapper.insert(entity);
        return queryService.getAircraftType(input.icaoCode());
    }

    @Transactional
    public AircraftType updateAircraftType(String id, AircraftTypeUpsertRequest request) {
        AircraftTypeInput input = validateAircraftType(request);
        AircraftTypeEntity existing = aircraftTypeMapper.selectById(id);
        if (existing == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "机型模板不存在");
        }
        AircraftTypeEntity duplicate = aircraftTypeMapper.selectOne(
                new LambdaQueryWrapper<AircraftTypeEntity>()
                        .eq(AircraftTypeEntity::getIcaoCode, input.icaoCode()));
        if (duplicate != null && !duplicate.getId().equals(id)) {
            throw new ApiException(ErrorCode.CONFLICT, "机型代码已存在");
        }
        aircraftTypeMapper.update(null, new LambdaUpdateWrapper<AircraftTypeEntity>()
                .eq(AircraftTypeEntity::getId, id)
                .set(AircraftTypeEntity::getIcaoCode, input.icaoCode())
                .set(AircraftTypeEntity::getName, input.name())
                .set(AircraftTypeEntity::getCategory, input.category())
                .set(AircraftTypeEntity::getTasKt, input.tasKt())
                .set(AircraftTypeEntity::getFuelFlowKgH, input.fuelFlowKgH())
                .set(AircraftTypeEntity::getMtowKg, input.mtowKg())
                .set(AircraftTypeEntity::getMlwKg, input.mlwKg())
                .set(AircraftTypeEntity::getMzfwKg, input.mzfwKg())
                .set(AircraftTypeEntity::getDowKg, input.dowKg())
                .set(AircraftTypeEntity::getMaxFuelKg, input.maxFuelKg())
                .set(AircraftTypeEntity::getRunwayLenM, input.runwayLenM()));
        return queryService.getAircraftType(id);
    }

    @Transactional
    public FuelPolicy createFuelPolicy(FuelPolicyUpsertRequest request) {
        FuelPolicyInput input = validateFuelPolicy(request);
        String id;
        do {
            id = "fp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        } while (fuelPolicyMapper.selectById(id) != null);
        FuelPolicyEntity entity = new FuelPolicyEntity();
        entity.setId(id);
        entity.setName(input.name());
        entity.setParams(writeFuelPolicyParams(input));
        fuelPolicyMapper.insert(entity);
        return queryService.getFuelPolicy(id);
    }

    @Transactional
    public FuelPolicy updateFuelPolicy(String id, FuelPolicyUpsertRequest request) {
        FuelPolicyInput input = validateFuelPolicy(request);
        if (fuelPolicyMapper.selectById(id) == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "燃油政策模板不存在");
        }
        fuelPolicyMapper.update(null, new LambdaUpdateWrapper<FuelPolicyEntity>()
                .eq(FuelPolicyEntity::getId, id)
                .set(FuelPolicyEntity::getName, input.name())
                .set(FuelPolicyEntity::getParams, writeFuelPolicyParams(input)));
        return queryService.getFuelPolicy(id);
    }

    private void applyAircraftType(AircraftTypeEntity entity, AircraftTypeInput input) {
        entity.setIcaoCode(input.icaoCode());
        entity.setName(input.name());
        entity.setCategory(input.category());
        entity.setTasKt(input.tasKt());
        entity.setFuelFlowKgH(input.fuelFlowKgH());
        entity.setMtowKg(input.mtowKg());
        entity.setMlwKg(input.mlwKg());
        entity.setMzfwKg(input.mzfwKg());
        entity.setDowKg(input.dowKg());
        entity.setMaxFuelKg(input.maxFuelKg());
        entity.setRunwayLenM(input.runwayLenM());
    }

    private AircraftTypeInput validateAircraftType(AircraftTypeUpsertRequest request) {
        if (request == null) {
            throw ApiException.validation("request", "请求体不能为空");
        }
        String icaoCode = trimToNull(request.getIcaoCode());
        if (icaoCode == null) {
            throw ApiException.validation("icaoCode", "机型代码不能为空");
        }
        icaoCode = icaoCode.toUpperCase(Locale.ROOT);
        if (!AIRCRAFT_ICAO.matcher(icaoCode).matches()) {
            throw ApiException.validation("icaoCode", "机型代码必须为 2–8 位大写字母或数字");
        }
        String name = requireText(request.getName(), "name", 128, "机型名称不能为空且不超过 128 字符");
        String category = trimToNull(request.getCategory());
        if (category == null) {
            throw ApiException.validation("category", "机型类别不能为空");
        }
        category = category.toUpperCase(Locale.ROOT);
        if (category.length() > 32) {
            throw ApiException.validation("category", "机型类别不能超过 32 字符");
        }
        BigDecimal tasKt = requireRange(request.getTasKt(), "tasKt", 1, 2000, "巡航真空速必须在 1..2000 kt 之间");
        BigDecimal fuelFlowKgH = requireRange(request.getFuelFlowKgH(), "fuelFlowKgH", 1, 100000,
                "燃油流量必须在 1..100000 kg/h 之间");
        Long mtowKg = requireWeight(request.getMtowKg(), "mtowKg", 1, "最大起飞重量必须大于 0");
        Long mlwKg = requireWeight(request.getMlwKg(), "mlwKg", 1, "最大着陆重量必须大于 0");
        Long mzfwKg = requireWeight(request.getMzfwKg(), "mzfwKg", 1, "最大无油重量必须大于 0");
        Long dowKg = requireWeight(request.getDowKg(), "dowKg", 1, "使用空重必须大于 0");
        Long maxFuelKg = requireWeight(request.getMaxFuelKg(), "maxFuelKg", 0, "最大燃油量不能为负数");
        Integer runwayLenM = request.getRunwayLenM();
        if (runwayLenM == null || runwayLenM < 0 || runwayLenM > 10000) {
            throw ApiException.validation("runwayLenM", "所需跑道长度必须在 0..10000 m 之间");
        }
        if (dowKg > mzfwKg) {
            throw ApiException.validation("mzfwKg", "最大无油重量不能小于使用空重");
        }
        if (mzfwKg > mlwKg) {
            throw ApiException.validation("mlwKg", "最大着陆重量不能小于最大无油重量");
        }
        if (mlwKg > mtowKg) {
            throw ApiException.validation("mtowKg", "最大起飞重量不能小于最大着陆重量");
        }
        return new AircraftTypeInput(icaoCode, name, category, tasKt, fuelFlowKgH,
                mtowKg, mlwKg, mzfwKg, dowKg, maxFuelKg, runwayLenM);
    }

    private FuelPolicyInput validateFuelPolicy(FuelPolicyUpsertRequest request) {
        if (request == null) {
            throw ApiException.validation("request", "请求体不能为空");
        }
        String name = requireText(request.getName(), "name", 128, "政策名称不能为空且不超过 128 字符");
        BigDecimal contingencyPct = requireRange(request.getContingencyPct(), "contingencyPct", 0, 100,
                "备用油比例必须在 0..100% 之间");
        Integer finalReserveMin = request.getFinalReserveMin();
        if (finalReserveMin == null || finalReserveMin < 15 || finalReserveMin > 120) {
            throw ApiException.validation("finalReserveMin", "最终储备时间必须在 15..120 分钟之间");
        }
        BigDecimal holdingFlowKgH = request.getHoldingFlowKgH();
        if (holdingFlowKgH == null || holdingFlowKgH.compareTo(BigDecimal.ZERO) <= 0
                || holdingFlowKgH.compareTo(BigDecimal.valueOf(100000)) > 0) {
            throw ApiException.validation("holdingFlowKgH", "等待燃油流量必须大于 0 且不超过 100000 kg/h");
        }
        BigDecimal taxiKg = request.getTaxiKg();
        if (taxiKg == null || taxiKg.compareTo(BigDecimal.ZERO) < 0
                || taxiKg.compareTo(BigDecimal.valueOf(100000)) > 0) {
            throw ApiException.validation("taxiKg", "滑行燃油不能为负数且不超过 100000 kg");
        }
        Integer taxiMin = request.getTaxiMin() == null ? 15 : request.getTaxiMin();
        if (taxiMin < 0 || taxiMin > 240) {
            throw ApiException.validation("taxiMin", "滑行时间必须在 0..240 分钟之间");
        }
        boolean tankeringEnabled = Boolean.TRUE.equals(request.getTankeringEnabled());
        return new FuelPolicyInput(name, contingencyPct, finalReserveMin, holdingFlowKgH, taxiKg,
                taxiMin, tankeringEnabled);
    }

    private String writeFuelPolicyParams(FuelPolicyInput input) {
        FuelPolicyParams params = new FuelPolicyParams(
                input.contingencyPct(),
                input.finalReserveMin(),
                input.holdingFlowKgH(),
                input.taxiKg(),
                input.taxiMin(),
                input.tankeringEnabled());
        try {
            return objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize fuel policy params", ex);
        }
    }

    private static Long requireWeight(Long value, String field, long min, String message) {
        if (value == null || value < min || value > MAX_WEIGHT_KG) {
            throw ApiException.validation(field, message);
        }
        return value;
    }

    private AirportEntity findAirport(String icao) {
        return airportMapper.selectOne(
                new LambdaQueryWrapper<AirportEntity>().eq(AirportEntity::getIcao, icao));
    }

    private WaypointEntity findWaypoint(String ident) {
        return waypointMapper.selectOne(
                new LambdaQueryWrapper<WaypointEntity>().eq(WaypointEntity::getIdent, ident));
    }

    private AirwayEntity findAirwayByDesignator(String designator) {
        return airwayMapper.selectOne(
                new LambdaQueryWrapper<AirwayEntity>().eq(AirwayEntity::getDesignator, designator));
    }

    private void replaceRunways(Long airportId, List<RunwayInput> runways) {
        runwayMapper.delete(new LambdaQueryWrapper<RunwayEntity>().eq(RunwayEntity::getAirportId, airportId));
        for (RunwayInput input : runways) {
            RunwayEntity entity = new RunwayEntity();
            entity.setAirportId(airportId);
            entity.setDesignator(input.designator());
            entity.setLengthM(input.lengthM());
            entity.setHeadingDeg(input.headingDeg());
            entity.setSurface(input.surface());
            entity.setIls(input.ils());
            runwayMapper.insert(entity);
        }
    }

    private void replaceSegments(Long airwayId, List<SegmentInput> segments) {
        airwaySegmentMapper.delete(
                new LambdaQueryWrapper<AirwaySegmentEntity>().eq(AirwaySegmentEntity::getAirwayId, airwayId));
        for (SegmentInput input : segments) {
            AirwaySegmentEntity entity = new AirwaySegmentEntity();
            entity.setAirwayId(airwayId);
            entity.setSeq(input.seq());
            entity.setFromIdent(input.fromIdent());
            entity.setToIdent(input.toIdent());
            entity.setDistanceNm(input.distanceNm());
            entity.setRouteType(input.routeType());
            airwaySegmentMapper.insert(entity);
        }
    }

    private AirportInput validateAirport(AirportUpsertRequest request, boolean creating, String pathIcao) {
        if (request == null) {
            throw ApiException.validation("request", "请求体不能为空");
        }
        String bodyIcao = trimToNull(request.getIcao());
        String icao;
        if (creating) {
            icao = requireIcao(bodyIcao, "icao");
        } else {
            icao = pathIcao;
            if (bodyIcao != null && !bodyIcao.equals(pathIcao)) {
                throw ApiException.validation("icao", "请求体 ICAO 与路径不一致");
            }
        }
        String iata = trimToNull(request.getIata());
        if (iata != null) {
            iata = iata.toUpperCase(Locale.ROOT);
            if (!IATA.matcher(iata).matches()) {
                throw ApiException.validation("iata", "IATA 必须为 3 位大写字母");
            }
        }
        String name = requireText(request.getName(), "name", 128, "机场名称不能为空且不超过 128 字符");
        String city = requireText(request.getCity(), "city", 64, "城市不能为空且不超过 64 字符");
        String country = requireText(request.getCountry(), "country", 64, "国家不能为空且不超过 64 字符");
        BigDecimal lat = requireRange(request.getLat(), "lat", -90, 90, "纬度必须在 -90..90 之间");
        BigDecimal lon = requireRange(request.getLon(), "lon", -180, 180, "经度必须在 -180..180 之间");
        Integer elevationFt = request.getElevationFt();
        if (elevationFt == null || elevationFt < -1000 || elevationFt > 20000) {
            throw ApiException.validation("elevationFt", "标高必须在 -1000..20000 ft 之间");
        }
        String tz = trimToNull(request.getTz());
        if (tz != null && tz.length() > 64) {
            throw ApiException.validation("tz", "时区不能超过 64 字符");
        }
        List<RunwayInput> runways = validateRunways(request.getRunways());
        return new AirportInput(icao, iata, name, city, country, lat, lon, elevationFt, tz, runways);
    }

    private List<RunwayInput> validateRunways(List<Runway> runways) {
        if (runways == null || runways.isEmpty()) {
            return List.of();
        }
        if (runways.size() > 20) {
            throw ApiException.validation("runways", "跑道数量不能超过 20");
        }
        List<RunwayInput> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Runway runway : runways) {
            if (runway == null) {
                throw ApiException.validation("runways", "跑道项不能为空");
            }
            String designator = trimToNull(runway.getDesignator());
            if (designator == null || !RUNWAY_DESIGNATOR.matcher(designator.toUpperCase(Locale.ROOT)).matches()) {
                throw ApiException.validation("runways.designator", "跑道编号必须为 1–8 位数字/大写字母/斜杠");
            }
            designator = designator.toUpperCase(Locale.ROOT);
            if (!seen.add(designator)) {
                throw ApiException.validation("runways.designator", "跑道编号不能重复：" + designator);
            }
            Integer lengthM = runway.getLengthM();
            if (lengthM == null || lengthM < 500 || lengthM > 6000) {
                throw ApiException.validation("runways.lengthM", "跑道长度必须在 500..6000 m 之间");
            }
            BigDecimal heading = runway.getHeadingDeg();
            if (heading != null && (heading.compareTo(BigDecimal.ZERO) < 0
                    || heading.compareTo(new BigDecimal("360")) > 0)) {
                throw ApiException.validation("runways.headingDeg", "跑道航向必须在 0..360 之间");
            }
            String surface = trimToNull(runway.getSurface());
            if (surface != null && surface.length() > 32) {
                throw ApiException.validation("runways.surface", "道面不能超过 32 字符");
            }
            boolean ils = Boolean.TRUE.equals(runway.getIls());
            result.add(new RunwayInput(designator, lengthM, heading, surface, ils));
        }
        return result;
    }

    private WaypointInput validateWaypoint(WaypointUpsertRequest request, boolean creating, String pathIdent) {
        if (request == null) {
            throw ApiException.validation("request", "请求体不能为空");
        }
        String bodyIdent = trimToNull(request.getIdent());
        String ident;
        if (creating) {
            ident = requireWaypointIdent(bodyIdent);
        } else {
            ident = pathIdent;
            if (bodyIdent != null && !bodyIdent.equals(pathIdent)) {
                throw ApiException.validation("ident", "请求体识别码与路径不一致");
            }
        }
        BigDecimal lat = requireRange(request.getLat(), "lat", -90, 90, "纬度必须在 -90..90 之间");
        BigDecimal lon = requireRange(request.getLon(), "lon", -180, 180, "经度必须在 -180..180 之间");
        String type = trimToNull(request.getType());
        if (type == null) {
            type = "FIX";
        }
        if (type.length() > 16) {
            throw ApiException.validation("type", "航路点类型不能超过 16 字符");
        }
        String region = trimToNull(request.getRegion());
        if (region != null && region.length() > 32) {
            throw ApiException.validation("region", "区域不能超过 32 字符");
        }
        return new WaypointInput(ident, lat, lon, type, region);
    }

    private AirwayInput validateAirway(AirwayUpsertRequest request) {
        if (request == null) {
            throw ApiException.validation("request", "请求体不能为空");
        }
        String designator = trimToNull(request.getDesignator());
        if (designator == null) {
            throw ApiException.validation("designator", "航路代号不能为空");
        }
        designator = designator.toUpperCase(Locale.ROOT);
        if (!AIRWAY_DESIGNATOR.matcher(designator).matches()) {
            throw ApiException.validation("designator", "航路代号必须为 1–8 位大写字母或数字");
        }
        String type = trimToNull(request.getType());
        if (type == null) {
            type = "RNAV";
        }
        if (type.length() > 16) {
            throw ApiException.validation("type", "航路类型不能超过 16 字符");
        }
        Integer lowerFt = request.getLowerFt();
        Integer upperFt = request.getUpperFt();
        if (lowerFt != null && lowerFt < 0) {
            throw ApiException.validation("lowerFt", "下限高度不能为负数");
        }
        if (upperFt != null && upperFt < 0) {
            throw ApiException.validation("upperFt", "上限高度不能为负数");
        }
        if (lowerFt != null && upperFt != null && lowerFt > upperFt) {
            throw ApiException.validation("lowerFt", "下限高度不能高于上限高度");
        }
        List<AirwaySegment> segments = request.getSegments();
        if (segments == null || segments.isEmpty()) {
            throw ApiException.validation("segments", "航路至少需要一个航段");
        }
        if (segments.size() > 500) {
            throw ApiException.validation("segments", "航段数量不能超过 500");
        }
        List<SegmentInput> result = new ArrayList<>();
        Set<Integer> seqs = new HashSet<>();
        for (AirwaySegment segment : segments) {
            if (segment == null) {
                throw ApiException.validation("segments", "航段项不能为空");
            }
            Integer seq = segment.getSeq();
            if (seq == null || seq < 1) {
                throw ApiException.validation("segments.seq", "航段序号必须 >= 1");
            }
            if (!seqs.add(seq)) {
                throw ApiException.validation("segments.seq", "航段序号不能重复：" + seq);
            }
            String fromIdent = requireIdent(segment.getFromIdent(), "segments.fromIdent");
            String toIdent = requireIdent(segment.getToIdent(), "segments.toIdent");
            BigDecimal distance = segment.getDistanceNm();
            if (distance == null || distance.compareTo(BigDecimal.ZERO) <= 0) {
                throw ApiException.validation("segments.distanceNm", "航段距离必须大于 0");
            }
            String routeType = trimToNull(segment.getRouteType());
            if (routeType == null) {
                routeType = "RNAV";
            }
            if (routeType.length() > 16) {
                throw ApiException.validation("segments.routeType", "航路类型不能超过 16 字符");
            }
            result.add(new SegmentInput(seq, fromIdent, toIdent, distance, routeType));
        }
        return new AirwayInput(designator, type, lowerFt, upperFt, result);
    }

    private static String requireIcao(String value, String field) {
        String normalized = trimToNull(value);
        if (normalized == null || !ICAO.matcher(normalized).matches()) {
            throw ApiException.validation(field, "机场 ICAO 必须为 4 位大写字母");
        }
        return normalized;
    }

    private static String requireWaypointIdent(String value) {
        String normalized = trimToNull(value);
        if (normalized == null || !WAYPOINT_IDENT.matcher(normalized).matches()) {
            throw ApiException.validation("ident", "航路点识别码必须为 1–5 位大写字母或数字");
        }
        return normalized;
    }

    private static String requireIdent(String value, String field) {
        String normalized = trimToNull(value);
        if (normalized == null) {
            throw ApiException.validation(field, "航段端点不能为空");
        }
        normalized = normalized.toUpperCase(Locale.ROOT);
        if (!WAYPOINT_IDENT.matcher(normalized).matches()) {
            throw ApiException.validation(field, "航段端点必须为 1–5 位大写字母或数字");
        }
        return normalized;
    }

    private static String requireText(String value, String field, int maxLength, String message) {
        String normalized = trimToNull(value);
        if (normalized == null || normalized.length() > maxLength) {
            throw ApiException.validation(field, message);
        }
        return normalized;
    }

    private static BigDecimal requireRange(BigDecimal value, String field, int min, int max, String message) {
        if (value == null
                || value.compareTo(BigDecimal.valueOf(min)) < 0
                || value.compareTo(BigDecimal.valueOf(max)) > 0) {
            throw ApiException.validation(field, message);
        }
        return value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Waypoint toWaypoint(String ident, BigDecimal lat, BigDecimal lon, String type, String region) {
        Waypoint waypoint = new Waypoint();
        waypoint.setIdent(ident);
        waypoint.setLat(lat);
        waypoint.setLon(lon);
        waypoint.setType(type);
        if (region != null) {
            waypoint.setRegion(region);
        }
        return waypoint;
    }

    private record AirportInput(String icao, String iata, String name, String city, String country,
                                BigDecimal lat, BigDecimal lon, Integer elevationFt, String tz,
                                List<RunwayInput> runways) {
    }

    private record RunwayInput(String designator, Integer lengthM, BigDecimal headingDeg, String surface,
                               boolean ils) {
    }

    private record WaypointInput(String ident, BigDecimal lat, BigDecimal lon, String type, String region) {
    }

    private record AirwayInput(String designator, String type, Integer lowerFt, Integer upperFt,
                               List<SegmentInput> segments) {
    }

    private record SegmentInput(int seq, String fromIdent, String toIdent, BigDecimal distanceNm,
                                String routeType) {
    }

    private record AircraftTypeInput(String icaoCode, String name, String category, BigDecimal tasKt,
                                     BigDecimal fuelFlowKgH, Long mtowKg, Long mlwKg, Long mzfwKg,
                                     Long dowKg, Long maxFuelKg, Integer runwayLenM) {
    }

    private record FuelPolicyInput(String name, BigDecimal contingencyPct, Integer finalReserveMin,
                                   BigDecimal holdingFlowKgH, BigDecimal taxiKg, Integer taxiMin,
                                   boolean tankeringEnabled) {
    }
}
