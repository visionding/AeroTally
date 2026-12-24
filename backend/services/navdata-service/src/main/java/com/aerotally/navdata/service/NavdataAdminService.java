package com.aerotally.navdata.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.navdata.domain.entity.AirportEntity;
import com.aerotally.navdata.domain.entity.AirwayEntity;
import com.aerotally.navdata.domain.entity.AirwaySegmentEntity;
import com.aerotally.navdata.domain.entity.RunwayEntity;
import com.aerotally.navdata.domain.entity.WaypointEntity;
import com.aerotally.navdata.domain.mapper.AirportEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwayEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwaySegmentEntityMapper;
import com.aerotally.navdata.domain.mapper.RunwayEntityMapper;
import com.aerotally.navdata.domain.mapper.WaypointEntityMapper;
import com.aerotally.navdata.generated.model.AirportDetail;
import com.aerotally.navdata.generated.model.AirportUpsertRequest;
import com.aerotally.navdata.generated.model.AirwayDetail;
import com.aerotally.navdata.generated.model.AirwaySegment;
import com.aerotally.navdata.generated.model.AirwayUpsertRequest;
import com.aerotally.navdata.generated.model.Runway;
import com.aerotally.navdata.generated.model.Waypoint;
import com.aerotally.navdata.generated.model.WaypointUpsertRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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

    private final AirportEntityMapper airportMapper;
    private final RunwayEntityMapper runwayMapper;
    private final WaypointEntityMapper waypointMapper;
    private final AirwayEntityMapper airwayMapper;
    private final AirwaySegmentEntityMapper airwaySegmentMapper;
    private final NavdataQueryService queryService;

    public NavdataAdminService(AirportEntityMapper airportMapper,
                               RunwayEntityMapper runwayMapper,
                               WaypointEntityMapper waypointMapper,
                               AirwayEntityMapper airwayMapper,
                               AirwaySegmentEntityMapper airwaySegmentMapper,
                               NavdataQueryService queryService) {
        this.airportMapper = airportMapper;
        this.runwayMapper = runwayMapper;
        this.waypointMapper = waypointMapper;
        this.airwayMapper = airwayMapper;
        this.airwaySegmentMapper = airwaySegmentMapper;
        this.queryService = queryService;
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
}
