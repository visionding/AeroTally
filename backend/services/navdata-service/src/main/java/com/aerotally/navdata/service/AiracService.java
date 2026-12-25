package com.aerotally.navdata.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.navdata.domain.entity.AiracImportJobEntity;
import com.aerotally.navdata.domain.entity.AirportEntity;
import com.aerotally.navdata.domain.entity.AirwayEntity;
import com.aerotally.navdata.domain.entity.AirwaySegmentEntity;
import com.aerotally.navdata.domain.entity.NavdataCycleEntity;
import com.aerotally.navdata.domain.entity.RunwayEntity;
import com.aerotally.navdata.domain.entity.WaypointEntity;
import com.aerotally.navdata.domain.mapper.AiracImportJobEntityMapper;
import com.aerotally.navdata.domain.mapper.AirportEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwayEntityMapper;
import com.aerotally.navdata.domain.mapper.AirwaySegmentEntityMapper;
import com.aerotally.navdata.domain.mapper.NavdataCycleEntityMapper;
import com.aerotally.navdata.domain.mapper.RunwayEntityMapper;
import com.aerotally.navdata.domain.mapper.WaypointEntityMapper;
import com.aerotally.navdata.generated.model.AiracCycleSummary;
import com.aerotally.navdata.generated.model.AiracImportError;
import com.aerotally.navdata.generated.model.AiracImportJob;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * AIRAC cycle lifecycle: staged JSON sample import into DRAFT cycles and atomic publish.
 *
 * <p>Reference tables are global (not versioned by cycle); imported data stays staged in the import job
 * until the DRAFT cycle is published, at which point it is upserted into the reference tables in one
 * transaction and the previous ACTIVE cycle becomes EXPIRED.
 */
@Service
public class AiracService {

    private static final int MAX_ERRORS = 20;
    private static final long MAX_FILE_BYTES = 20L * 1024 * 1024;
    private static final Pattern AIRAC_CODE = Pattern.compile("^[0-9]{4}$");
    private static final Pattern ICAO = Pattern.compile("^[A-Z]{4}$");
    private static final Pattern IATA = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern IDENT = Pattern.compile("^[A-Z0-9]{1,5}$");
    private static final Pattern AIRWAY_DESIGNATOR = Pattern.compile("^[A-Z0-9]{1,8}$");
    private static final Pattern RUNWAY_DESIGNATOR = Pattern.compile("^[0-9A-Z/]{1,8}$");
    private static final int MAX_ZIP_ENTRIES = 64;
    private static final int MAX_RUNWAYS_PER_AIRPORT = 20;
    private static final int MAX_SEGMENTS_PER_AIRWAY = 500;
    private static final List<String> AIRPORT_COLUMNS = List.of(
            "icao", "iata", "name", "city", "country", "lat", "lon", "elevationFt", "tz");
    private static final List<String> AIRPORT_REQUIRED = List.of(
            "icao", "name", "city", "country", "lat", "lon", "elevationFt");
    private static final List<String> RUNWAY_COLUMNS = List.of(
            "airportIcao", "designator", "lengthM", "headingDeg", "surface", "ils");
    private static final List<String> RUNWAY_REQUIRED = List.of("airportIcao", "designator", "lengthM");
    private static final List<String> WAYPOINT_COLUMNS = List.of("ident", "lat", "lon", "type", "region");
    private static final List<String> WAYPOINT_REQUIRED = List.of("ident", "lat", "lon");
    private static final List<String> AIRWAY_COLUMNS = List.of("designator", "type", "lowerFt", "upperFt");
    private static final List<String> AIRWAY_REQUIRED = List.of("designator");
    private static final List<String> SEGMENT_COLUMNS = List.of(
            "airwayDesignator", "seq", "fromIdent", "toIdent", "distanceNm", "routeType");
    private static final List<String> SEGMENT_REQUIRED = List.of(
            "airwayDesignator", "seq", "fromIdent", "toIdent", "distanceNm");
    private static final Set<String> CSV_FILE_NAMES = Set.of(
            "airports.csv", "runways.csv", "waypoints.csv", "airways.csv", "airway_segments.csv");

    private final NavdataCycleEntityMapper cycleMapper;
    private final AiracImportJobEntityMapper jobMapper;
    private final AirportEntityMapper airportMapper;
    private final RunwayEntityMapper runwayMapper;
    private final WaypointEntityMapper waypointMapper;
    private final AirwayEntityMapper airwayMapper;
    private final AirwaySegmentEntityMapper airwaySegmentMapper;
    private final ObjectMapper objectMapper;

    public AiracService(NavdataCycleEntityMapper cycleMapper,
                        AiracImportJobEntityMapper jobMapper,
                        AirportEntityMapper airportMapper,
                        RunwayEntityMapper runwayMapper,
                        WaypointEntityMapper waypointMapper,
                        AirwayEntityMapper airwayMapper,
                        AirwaySegmentEntityMapper airwaySegmentMapper,
                        ObjectMapper objectMapper) {
        this.cycleMapper = cycleMapper;
        this.jobMapper = jobMapper;
        this.airportMapper = airportMapper;
        this.runwayMapper = runwayMapper;
        this.waypointMapper = waypointMapper;
        this.airwayMapper = airwayMapper;
        this.airwaySegmentMapper = airwaySegmentMapper;
        this.objectMapper = objectMapper;
    }

    public List<AiracCycleSummary> listCycles() {
        List<NavdataCycleEntity> cycles = cycleMapper.selectList(
                new QueryWrapper<NavdataCycleEntity>().orderByDesc("effective_from").orderByDesc("id"));
        return cycles.stream().map(this::toSummary).toList();
    }

    @Transactional
    public AiracImportJob importFile(MultipartFile file, String airacCode, OffsetDateTime effectiveFrom,
                                     OffsetDateTime effectiveTo) {
        String code = airacCode == null ? null : airacCode.trim();
        if (code == null || !AIRAC_CODE.matcher(code).matches()) {
            throw ApiException.validation("airacCode", "AIRAC 代码必须为 4 位数字");
        }
        if (effectiveFrom == null || effectiveTo == null) {
            throw ApiException.validation("effectiveFrom", "生效时间不能为空");
        }
        if (!effectiveFrom.isBefore(effectiveTo)) {
            throw ApiException.validation("effectiveTo", "生效结束时间必须晚于开始时间");
        }
        if (file == null || file.isEmpty()) {
            throw ApiException.validation("file", "导入文件不能为空");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw ApiException.validation("file", "导入文件不能超过 20MB");
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        boolean jsonFile = filename.endsWith(".json");
        boolean zipFile = filename.endsWith(".zip");
        if (!jsonFile && !zipFile) {
            throw ApiException.validation("file", "仅支持 .json 或 .zip 文件");
        }
        NavdataCycleEntity existingCycle = findCycleByCode(code);
        if (existingCycle != null && !"DRAFT".equals(existingCycle.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "AIRAC 代码已存在且非 DRAFT 周期");
        }

        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (IOException ex) {
            throw ApiException.validation("file", "读取导入文件失败");
        }

        List<AiracImportError> errors = new ArrayList<>();
        ParsedData parsed = jsonFile
                ? parseJsonPayload(new String(rawBytes, StandardCharsets.UTF_8), errors)
                : parseZipPayload(rawBytes, errors);
        List<AirportPayload> airports = parsed.airports();
        List<WaypointPayload> waypoints = parsed.waypoints();
        List<AirwayPayload> airways = parsed.airways();
        int processed = parsed.processed();
        int failed = parsed.failed();

        boolean completed = failed == 0 && errors.isEmpty();
        String payloadJson = null;
        if (completed) {
            StoredPayload stored = new StoredPayload(airports, waypoints, airways);
            try {
                payloadJson = objectMapper.writeValueAsString(stored);
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("Failed to serialize staged AIRAC payload", ex);
            }
            if (existingCycle == null) {
                NavdataCycleEntity cycle = new NavdataCycleEntity();
                cycle.setAiracCode(code);
                cycle.setEffectiveFrom(effectiveFrom);
                cycle.setEffectiveTo(effectiveTo);
                cycle.setStatus("DRAFT");
                cycle.setAirportCount(airports.size());
                cycle.setAirwayCount(airways.size());
                cycle.setWaypointCount(waypoints.size());
                cycleMapper.insert(cycle);
            } else {
                cycleMapper.update(null, new LambdaUpdateWrapper<NavdataCycleEntity>()
                        .eq(NavdataCycleEntity::getId, existingCycle.getId())
                        .set(NavdataCycleEntity::getEffectiveFrom, effectiveFrom)
                        .set(NavdataCycleEntity::getEffectiveTo, effectiveTo)
                        .set(NavdataCycleEntity::getStatus, "DRAFT")
                        .set(NavdataCycleEntity::getAirportCount, airports.size())
                        .set(NavdataCycleEntity::getAirwayCount, airways.size())
                        .set(NavdataCycleEntity::getWaypointCount, waypoints.size()));
            }
        }

        AiracImportJobEntity job = new AiracImportJobEntity();
        job.setAiracCode(code);
        job.setEffectiveFrom(effectiveFrom);
        job.setEffectiveTo(effectiveTo);
        job.setStatus(completed ? "COMPLETED" : "FAILED");
        job.setProcessed(processed);
        job.setFailed(failed);
        job.setErrors(writeErrors(errors));
        job.setPayload(payloadJson);
        job.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        jobMapper.insert(job);
        return toJob(job, errors);
    }

    private ParsedData parseJsonPayload(String raw, List<AiracImportError> errors) {
        List<AirportPayload> airports = new ArrayList<>();
        List<WaypointPayload> waypoints = new ArrayList<>();
        List<AirwayPayload> airways = new ArrayList<>();
        int processed = 0;
        int failed = 0;

        JsonNode root = null;
        try {
            root = objectMapper.readTree(raw);
        } catch (Exception ex) {
            addError(errors, 0, "file", "JSON 解析失败：" + summarize(ex.getMessage()));
        }
        if (root == null || !root.isObject()) {
            if (errors.isEmpty()) {
                addError(errors, 0, "file", "导入文件顶层必须为 JSON 对象");
            }
            return new ParsedData(airports, waypoints, airways, 0, 1);
        }
        JsonNode airportsNode = root.get("airports");
        if (airportsNode != null && !airportsNode.isNull()) {
            if (!airportsNode.isArray()) {
                addError(errors, 0, "airports", "airports 必须为数组");
                failed++;
            } else {
                Set<String> seenIcaos = new HashSet<>();
                for (int i = 0; i < airportsNode.size(); i++) {
                    processed++;
                    AirportPayload payload = parseAirport(airportsNode.get(i), i + 1,
                            "airports[" + (i + 1) + "]", seenIcaos, errors, false);
                    if (payload == null) {
                        failed++;
                    } else {
                        airports.add(payload);
                    }
                }
            }
        }
        JsonNode waypointsNode = root.get("waypoints");
        if (waypointsNode != null && !waypointsNode.isNull()) {
            if (!waypointsNode.isArray()) {
                addError(errors, 0, "waypoints", "waypoints 必须为数组");
                failed++;
            } else {
                Set<String> seenIdents = new HashSet<>();
                for (int i = 0; i < waypointsNode.size(); i++) {
                    processed++;
                    WaypointPayload payload = parseWaypoint(waypointsNode.get(i), i + 1,
                            "waypoints[" + (i + 1) + "]", seenIdents, errors, false);
                    if (payload == null) {
                        failed++;
                    } else {
                        waypoints.add(payload);
                    }
                }
            }
        }
        JsonNode airwaysNode = root.get("airways");
        if (airwaysNode != null && !airwaysNode.isNull()) {
            if (!airwaysNode.isArray()) {
                addError(errors, 0, "airways", "airways 必须为数组");
                failed++;
            } else {
                Set<String> seenDesignators = new HashSet<>();
                for (int i = 0; i < airwaysNode.size(); i++) {
                    processed++;
                    AirwayPayload payload = parseAirway(airwaysNode.get(i), i + 1,
                            "airways[" + (i + 1) + "]", seenDesignators, errors, false);
                    if (payload == null) {
                        failed++;
                    } else {
                        airways.add(payload);
                    }
                }
            }
        }
        if (failed == 0 && processed == 0) {
            addError(errors, 0, "file", "至少需要包含 airports、waypoints、airways 之一且非空");
            failed = 1;
        }
        return new ParsedData(airports, waypoints, airways, processed, failed);
    }

    private ParsedData parseZipPayload(byte[] bytes, List<AiracImportError> errors) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long totalBytes = 0;
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    addError(errors, 0, "file", "ZIP 文件条目数量不能超过 " + MAX_ZIP_ENTRIES);
                    return failedData();
                }
                if (entry.isDirectory()) {
                    continue;
                }
                String normalized = entry.getName().replace('\\', '/');
                if (normalized.startsWith("/") || normalized.equals("..") || normalized.startsWith("../")
                        || normalized.contains("/../") || normalized.endsWith("/..")) {
                    addError(errors, 0, "file", "ZIP 包含非法路径：" + truncate(entry.getName(), 80));
                    return failedData();
                }
                String lowerPath = normalized.toLowerCase(Locale.ROOT);
                if (lowerPath.contains("__macosx/")) {
                    continue;
                }
                String baseName = lowerPath.substring(lowerPath.lastIndexOf('/') + 1);
                if (baseName.isEmpty() || baseName.equals(".ds_store")) {
                    continue;
                }
                boolean recognized = baseName.equals("data.json") || CSV_FILE_NAMES.contains(baseName);
                if (!recognized) {
                    continue;
                }
                if (entries.containsKey(baseName)) {
                    addError(errors, 0, "file", "ZIP 中存在重复文件：" + baseName);
                    return failedData();
                }
                byte[] content = readZipEntry(zis, MAX_FILE_BYTES - totalBytes);
                if (content == null) {
                    addError(errors, 0, "file", "ZIP 解压后总大小不能超过 20MB");
                    return failedData();
                }
                totalBytes += content.length;
                entries.put(baseName, content);
            }
        } catch (IOException | IllegalArgumentException ex) {
            addError(errors, 0, "file", "ZIP 解析失败：" + summarize(ex.getMessage()));
            return failedData();
        }
        if (entries.isEmpty()) {
            addError(errors, 0, "file", "ZIP 至少需要包含 data.json 或 CSV 数据文件之一");
            return failedData();
        }
        boolean hasJson = entries.containsKey("data.json");
        boolean hasCsv = entries.keySet().stream().anyMatch(CSV_FILE_NAMES::contains);
        if (hasJson && hasCsv) {
            addError(errors, 0, "file", "ZIP 不能同时包含 data.json 与 CSV 数据文件");
            return failedData();
        }
        if (hasJson) {
            String raw = new String(entries.get("data.json"), StandardCharsets.UTF_8);
            return parseJsonPayload(raw, errors);
        }
        return parseCsvEntries(entries, errors);
    }

    private ParsedData parseCsvEntries(Map<String, byte[]> entries, List<AiracImportError> errors) {
        int processed = 0;
        int failed = 0;
        Map<String, AirportPayload> airportMap = new LinkedHashMap<>();
        List<WaypointPayload> waypoints = new ArrayList<>();
        Map<String, AirwayBuilder> airwayBuilders = new LinkedHashMap<>();

        if (entries.containsKey("airports.csv")) {
            CsvTable table = readCsv(entries.get("airports.csv"), "airports.csv",
                    AIRPORT_COLUMNS, AIRPORT_REQUIRED, errors);
            if (table == null) {
                failed++;
            } else {
                Set<String> seenIcaos = new HashSet<>();
                for (CsvRow row : table.rows()) {
                    processed++;
                    AirportPayload payload = parseAirport(row.node(), row.number(),
                            "airports.csv[" + row.number() + "]", seenIcaos, errors, true);
                    if (payload == null) {
                        failed++;
                    } else {
                        airportMap.put(payload.icao(), payload);
                    }
                }
            }
        }
        List<AirportPayload> airports = new ArrayList<>(airportMap.values());
        if (entries.containsKey("runways.csv")) {
            if (!entries.containsKey("airports.csv")) {
                addError(errors, 0, "runways.csv", "runways.csv 需要与 airports.csv 一起提供");
                failed++;
            } else {
                CsvTable table = readCsv(entries.get("runways.csv"), "runways.csv",
                        RUNWAY_COLUMNS, RUNWAY_REQUIRED, errors);
                if (table == null) {
                    failed++;
                } else {
                    Map<String, List<RunwayPayload>> runwaysByAirport = new LinkedHashMap<>();
                    Map<String, Set<String>> designatorsByAirport = new HashMap<>();
                    for (CsvRow row : table.rows()) {
                        processed++;
                        RunwayPayload runway = parseCsvRunway(row, airportMap, runwaysByAirport,
                                designatorsByAirport, errors);
                        if (runway == null) {
                            failed++;
                        }
                    }
                    airports = new ArrayList<>();
                    for (AirportPayload airport : airportMap.values()) {
                        List<RunwayPayload> runways = runwaysByAirport.getOrDefault(airport.icao(), List.of());
                        airports.add(new AirportPayload(airport.icao(), airport.iata(), airport.name(),
                                airport.city(), airport.country(), airport.lat(), airport.lon(),
                                airport.elevationFt(), airport.tz(), runways));
                    }
                }
            }
        }

        if (entries.containsKey("waypoints.csv")) {
            CsvTable table = readCsv(entries.get("waypoints.csv"), "waypoints.csv",
                    WAYPOINT_COLUMNS, WAYPOINT_REQUIRED, errors);
            if (table == null) {
                failed++;
            } else {
                Set<String> seenIdents = new HashSet<>();
                for (CsvRow row : table.rows()) {
                    processed++;
                    WaypointPayload payload = parseWaypoint(row.node(), row.number(),
                            "waypoints.csv[" + row.number() + "]", seenIdents, errors, true);
                    if (payload == null) {
                        failed++;
                    } else {
                        waypoints.add(payload);
                    }
                }
            }
        }

        if (entries.containsKey("airways.csv")) {
            CsvTable table = readCsv(entries.get("airways.csv"), "airways.csv",
                    AIRWAY_COLUMNS, AIRWAY_REQUIRED, errors);
            if (table == null) {
                failed++;
            } else {
                for (CsvRow row : table.rows()) {
                    processed++;
                    if (!parseCsvAirwayHead(row, airwayBuilders, errors)) {
                        failed++;
                    }
                }
            }
        }
        if (entries.containsKey("airway_segments.csv")) {
            if (!entries.containsKey("airways.csv")) {
                addError(errors, 0, "airway_segments.csv", "airway_segments.csv 需要与 airways.csv 一起提供");
                failed++;
            } else {
                CsvTable table = readCsv(entries.get("airway_segments.csv"), "airway_segments.csv",
                        SEGMENT_COLUMNS, SEGMENT_REQUIRED, errors);
                if (table == null) {
                    failed++;
                } else {
                    Map<String, Set<Integer>> seqsByAirway = new HashMap<>();
                    for (CsvRow row : table.rows()) {
                        processed++;
                        if (!parseCsvSegment(row, airwayBuilders, seqsByAirway, errors)) {
                            failed++;
                        }
                    }
                }
            }
        }

        List<AirwayPayload> airways = new ArrayList<>();
        for (AirwayBuilder builder : airwayBuilders.values()) {
            if (!builder.valid) {
                continue;
            }
            if (builder.segments.isEmpty()) {
                addError(errors, builder.row, "airways.csv[" + builder.row + "].segments",
                        "航路至少需要一个航段");
                failed++;
                continue;
            }
            airways.add(new AirwayPayload(builder.designator, builder.type, builder.lowerFt,
                    builder.upperFt, List.copyOf(builder.segments)));
        }

        if (failed == 0 && processed == 0) {
            addError(errors, 0, "file", "至少需要包含 airports、waypoints、airways 之一且非空");
            failed = 1;
        }
        return new ParsedData(airports, waypoints, airways, processed, failed);
    }

    private RunwayPayload parseCsvRunway(CsvRow row,
                                         Map<String, AirportPayload> airportMap,
                                         Map<String, List<RunwayPayload>> runwaysByAirport,
                                         Map<String, Set<String>> designatorsByAirport,
                                         List<AiracImportError> errors) {
        RowValidator v = new RowValidator(row.node(), row.number(),
                "runways.csv[" + row.number() + "]", errors, true);
        String airportIcao = v.text("airportIcao", true, 4, ICAO, "跑道所属机场 ICAO 必须为 4 位大写字母");
        if (airportIcao != null && !airportMap.containsKey(airportIcao)) {
            v.error("airportIcao", "机场不存在于 airports.csv：" + airportIcao);
        }
        String designator = v.text("designator", true, 8, RUNWAY_DESIGNATOR,
                "跑道编号必须为 1–8 位数字/大写字母/斜杠");
        Integer lengthM = v.integer("lengthM", true, 500, 6000, "跑道长度必须在 500..6000 m 之间");
        BigDecimal headingDeg = v.decimal("headingDeg", false, 0, 360, "跑道航向必须在 0..360 之间");
        String surface = v.text("surface", false, 32, null, "道面不能超过 32 字符");
        Boolean ils = v.bool("ils", false, "ils 必须为布尔值");
        if (airportIcao != null && designator != null) {
            Set<String> seen = designatorsByAirport.computeIfAbsent(airportIcao, key -> new HashSet<>());
            if (!seen.add(designator)) {
                v.error("designator", "跑道编号不能重复：" + designator);
            }
            List<RunwayPayload> existing = runwaysByAirport.get(airportIcao);
            if (existing != null && existing.size() >= MAX_RUNWAYS_PER_AIRPORT) {
                v.error("airportIcao", "同一机场跑道数量不能超过 " + MAX_RUNWAYS_PER_AIRPORT);
            }
        }
        if (v.failed()) {
            return null;
        }
        RunwayPayload runway = new RunwayPayload(designator, lengthM, headingDeg, surface,
                Boolean.TRUE.equals(ils));
        runwaysByAirport.computeIfAbsent(airportIcao, key -> new ArrayList<>()).add(runway);
        return runway;
    }

    private boolean parseCsvAirwayHead(CsvRow row, Map<String, AirwayBuilder> builders,
                                       List<AiracImportError> errors) {
        RowValidator v = new RowValidator(row.node(), row.number(),
                "airways.csv[" + row.number() + "]", errors, true);
        String designator = v.text("designator", true, 8, AIRWAY_DESIGNATOR,
                "航路代号必须为 1–8 位大写字母或数字");
        if (designator != null && builders.containsKey(designator)) {
            v.error("designator", "航路代号在文件中重复：" + designator);
        }
        String type = v.text("type", false, 16, null, "航路类型不能超过 16 字符");
        if (type == null) {
            type = "RNAV";
        }
        Integer lowerFt = v.integer("lowerFt", false, 0, 100000, "下限高度必须为 0..100000 的整数");
        Integer upperFt = v.integer("upperFt", false, 0, 100000, "上限高度必须为 0..100000 的整数");
        if (lowerFt != null && upperFt != null && lowerFt > upperFt) {
            v.error("lowerFt", "下限高度不能高于上限高度");
        }
        if (designator != null && !builders.containsKey(designator)) {
            builders.put(designator, new AirwayBuilder(designator, type, lowerFt, upperFt,
                    row.number(), !v.failed()));
        }
        return !v.failed();
    }

    private boolean parseCsvSegment(CsvRow row, Map<String, AirwayBuilder> builders,
                                    Map<String, Set<Integer>> seqsByAirway,
                                    List<AiracImportError> errors) {
        RowValidator v = new RowValidator(row.node(), row.number(),
                "airway_segments.csv[" + row.number() + "]", errors, true);
        String designator = v.text("airwayDesignator", true, 8, AIRWAY_DESIGNATOR,
                "航路代号必须为 1–8 位大写字母或数字");
        AirwayBuilder builder = designator == null ? null : builders.get(designator);
        if (designator != null && builder == null) {
            v.error("airwayDesignator", "航路不存在于 airways.csv：" + designator);
        }
        Integer seq = v.integer("seq", true, 1, 100000, "航段序号必须 >= 1");
        if (seq != null && designator != null) {
            Set<Integer> seqs = seqsByAirway.computeIfAbsent(designator, key -> new HashSet<>());
            if (!seqs.add(seq)) {
                v.error("seq", "航段序号不能重复：" + seq);
            }
        }
        String fromIdent = v.text("fromIdent", true, 5, IDENT, "航段起点必须为 1–5 位大写字母或数字");
        String toIdent = v.text("toIdent", true, 5, IDENT, "航段终点必须为 1–5 位大写字母或数字");
        BigDecimal distance = v.decimal("distanceNm", true, 0, 100000, "航段距离必须大于 0");
        if (distance != null && distance.compareTo(BigDecimal.ZERO) <= 0) {
            v.error("distanceNm", "航段距离必须大于 0");
        }
        String routeType = v.text("routeType", false, 16, null, "航路类型不能超过 16 字符");
        if (routeType == null) {
            routeType = "RNAV";
        }
        if (builder != null && builder.segments.size() >= MAX_SEGMENTS_PER_AIRWAY) {
            v.error("seq", "航路 " + designator + " 的航段数量不能超过 " + MAX_SEGMENTS_PER_AIRWAY);
        }
        if (v.failed()) {
            return false;
        }
        builder.segments.add(new AirwaySegmentPayload(seq, fromIdent, toIdent, distance, routeType));
        return true;
    }

    private CsvTable readCsv(byte[] content, String fileName, List<String> columns,
                             List<String> required, List<AiracImportError> errors) {
        String text = new String(content, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        List<ParsedCsvRow> parsedRows;
        try {
            parsedRows = parseCsvRows(text);
        } catch (CsvFormatException ex) {
            addError(errors, ex.row, fileName, ex.getMessage());
            return null;
        }
        if (parsedRows.isEmpty()) {
            addError(errors, 1, fileName, "CSV 文件为空");
            return null;
        }
        ParsedCsvRow headerRow = parsedRows.get(0);
        Map<String, Integer> indexByField = new LinkedHashMap<>();
        Map<String, String> canonicalByLower = new HashMap<>();
        for (String column : columns) {
            canonicalByLower.put(column.toLowerCase(Locale.ROOT), column);
        }
        List<String> unknown = new ArrayList<>();
        for (int i = 0; i < headerRow.cells().size(); i++) {
            String rawHeader = headerRow.cells().get(i).trim();
            if (rawHeader.isEmpty()) {
                continue;
            }
            String canonical = canonicalByLower.get(rawHeader.toLowerCase(Locale.ROOT));
            if (canonical == null) {
                unknown.add(rawHeader);
            } else if (indexByField.containsKey(canonical)) {
                addError(errors, headerRow.number(), fileName + "." + canonical,
                        "列重复：" + canonical);
                return null;
            } else {
                indexByField.put(canonical, i);
            }
        }
        if (!unknown.isEmpty()) {
            addError(errors, headerRow.number(), fileName, "存在未知列：" + String.join("、", unknown));
            return null;
        }
        List<String> missing = required.stream().filter(field -> !indexByField.containsKey(field)).toList();
        if (!missing.isEmpty()) {
            addError(errors, headerRow.number(), fileName, "缺少必需列：" + String.join("、", missing));
            return null;
        }
        List<CsvRow> dataRows = new ArrayList<>();
        for (int i = 1; i < parsedRows.size(); i++) {
            ParsedCsvRow row = parsedRows.get(i);
            if (row.cells().stream().allMatch(cell -> cell.trim().isEmpty())) {
                continue;
            }
            com.fasterxml.jackson.databind.node.ObjectNode node = objectMapper.createObjectNode();
            for (Map.Entry<String, Integer> entry : indexByField.entrySet()) {
                int index = entry.getValue();
                String value = index < row.cells().size() ? row.cells().get(index).trim() : "";
                if (value.isEmpty()) {
                    node.putNull(entry.getKey());
                } else {
                    node.put(entry.getKey(), value);
                }
            }
            dataRows.add(new CsvRow(row.number(), node));
        }
        return new CsvTable(dataRows);
    }

    private static List<ParsedCsvRow> parseCsvRows(String text) {
        List<ParsedCsvRow> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        boolean rowStarted = false;
        int rowNumber = 1;
        int index = 0;
        int length = text.length();
        while (index < length) {
            char ch = text.charAt(index);
            if (inQuotes) {
                if (ch == '"') {
                    if (index + 1 < length && text.charAt(index + 1) == '"') {
                        cell.append('"');
                        index += 2;
                    } else {
                        inQuotes = false;
                        index++;
                    }
                } else {
                    cell.append(ch);
                    index++;
                }
            } else if (ch == '"' && cell.length() == 0) {
                inQuotes = true;
                rowStarted = true;
                index++;
            } else if (ch == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
                rowStarted = true;
                index++;
            } else if (ch == '\r' || ch == '\n') {
                if (ch == '\r' && index + 1 < length && text.charAt(index + 1) == '\n') {
                    index++;
                }
                index++;
                if (rowStarted || !cells.isEmpty() || cell.length() > 0) {
                    cells.add(cell.toString());
                    rows.add(new ParsedCsvRow(rowNumber, List.copyOf(cells)));
                }
                cells = new ArrayList<>();
                cell.setLength(0);
                rowStarted = false;
                rowNumber++;
            } else {
                cell.append(ch);
                rowStarted = true;
                index++;
            }
        }
        if (inQuotes) {
            throw new CsvFormatException(rowNumber, "CSV 引号未闭合");
        }
        if (rowStarted || !cells.isEmpty() || cell.length() > 0) {
            cells.add(cell.toString());
            rows.add(new ParsedCsvRow(rowNumber, List.copyOf(cells)));
        }
        return rows;
    }

    private static byte[] readZipEntry(ZipInputStream zis, long remaining) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = zis.read(buffer)) != -1) {
            total += read;
            if (total > remaining) {
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static ParsedData failedData() {
        return new ParsedData(List.of(), List.of(), List.of(), 0, 1);
    }

    public AiracImportJob getImport(String publicId) {
        long jobId;
        try {
            jobId = PublicId.decode("imp", publicId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("id", "导入任务标识格式无效");
        }
        AiracImportJobEntity entity = jobMapper.selectById(jobId);
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "导入任务不存在");
        }
        return toJob(entity, readErrors(entity.getErrors()));
    }

    @Transactional
    public AiracCycleSummary publish(String publicCycleId) {
        long cycleId;
        try {
            cycleId = PublicId.decode("cy", publicCycleId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.validation("id", "周期标识格式无效");
        }
        NavdataCycleEntity cycle = cycleMapper.selectById(cycleId);
        if (cycle == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "AIRAC 周期不存在");
        }
        if (!"DRAFT".equals(cycle.getStatus())) {
            throw new ApiException(ErrorCode.CONFLICT, "仅 DRAFT 周期可发布");
        }
        List<AiracImportJobEntity> jobs = jobMapper.selectList(new QueryWrapper<AiracImportJobEntity>()
                .eq("airac_code", cycle.getAiracCode())
                .eq("status", "COMPLETED")
                .isNotNull("payload")
                .orderByDesc("created_at")
                .orderByDesc("id"));
        if (jobs.isEmpty()) {
            throw new ApiException(ErrorCode.CONFLICT, "周期缺少已通过校验的导入数据");
        }
        StoredPayload payload;
        try {
            payload = objectMapper.readValue(jobs.get(0).getPayload(), StoredPayload.class);
        } catch (JsonProcessingException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "周期暂存的导入数据不可用");
        }
        applyPayload(payload);

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        cycleMapper.update(null, new LambdaUpdateWrapper<NavdataCycleEntity>()
                .eq(NavdataCycleEntity::getStatus, "ACTIVE")
                .ne(NavdataCycleEntity::getId, cycleId)
                .set(NavdataCycleEntity::getStatus, "EXPIRED"));
        int airports = toInt(airportMapper.selectCount(null));
        int airways = toInt(airwayMapper.selectCount(null));
        int waypoints = toInt(waypointMapper.selectCount(null));
        cycleMapper.update(null, new LambdaUpdateWrapper<NavdataCycleEntity>()
                .eq(NavdataCycleEntity::getId, cycleId)
                .set(NavdataCycleEntity::getStatus, "ACTIVE")
                .set(NavdataCycleEntity::getPublishedAt, now)
                .set(NavdataCycleEntity::getAirportCount, airports)
                .set(NavdataCycleEntity::getAirwayCount, airways)
                .set(NavdataCycleEntity::getWaypointCount, waypoints));
        cycle.setStatus("ACTIVE");
        cycle.setPublishedAt(now);
        cycle.setAirportCount(airports);
        cycle.setAirwayCount(airways);
        cycle.setWaypointCount(waypoints);
        return toSummary(cycle);
    }

    private void applyPayload(StoredPayload payload) {
        if (payload.airports() != null) {
            for (AirportPayload airport : payload.airports()) {
                AirportEntity existing = airportMapper.selectOne(new LambdaQueryWrapper<AirportEntity>()
                        .eq(AirportEntity::getIcao, airport.icao()));
                Long airportId;
                if (existing == null) {
                    AirportEntity entity = new AirportEntity();
                    entity.setIcao(airport.icao());
                    entity.setIata(airport.iata());
                    entity.setName(airport.name());
                    entity.setCity(airport.city());
                    entity.setCountry(airport.country());
                    entity.setLat(airport.lat());
                    entity.setLon(airport.lon());
                    entity.setElevationFt(airport.elevationFt());
                    entity.setTz(airport.tz());
                    entity.setStatus("ACTIVE");
                    airportMapper.insert(entity);
                    airportId = entity.getId();
                } else {
                    airportId = existing.getId();
                    airportMapper.update(null, new LambdaUpdateWrapper<AirportEntity>()
                            .eq(AirportEntity::getId, airportId)
                            .set(AirportEntity::getIata, airport.iata())
                            .set(AirportEntity::getName, airport.name())
                            .set(AirportEntity::getCity, airport.city())
                            .set(AirportEntity::getCountry, airport.country())
                            .set(AirportEntity::getLat, airport.lat())
                            .set(AirportEntity::getLon, airport.lon())
                            .set(AirportEntity::getElevationFt, airport.elevationFt())
                            .set(AirportEntity::getTz, airport.tz())
                            .set(AirportEntity::getStatus, "ACTIVE"));
                }
                runwayMapper.delete(new LambdaQueryWrapper<RunwayEntity>()
                        .eq(RunwayEntity::getAirportId, airportId));
                if (airport.runways() != null) {
                    for (RunwayPayload runway : airport.runways()) {
                        RunwayEntity entity = new RunwayEntity();
                        entity.setAirportId(airportId);
                        entity.setDesignator(runway.designator());
                        entity.setLengthM(runway.lengthM());
                        entity.setHeadingDeg(runway.headingDeg());
                        entity.setSurface(runway.surface());
                        entity.setIls(runway.ils());
                        runwayMapper.insert(entity);
                    }
                }
            }
        }
        if (payload.waypoints() != null) {
            for (WaypointPayload waypoint : payload.waypoints()) {
                WaypointEntity existing = waypointMapper.selectOne(new LambdaQueryWrapper<WaypointEntity>()
                        .eq(WaypointEntity::getIdent, waypoint.ident()));
                if (existing == null) {
                    WaypointEntity entity = new WaypointEntity();
                    entity.setIdent(waypoint.ident());
                    entity.setLat(waypoint.lat());
                    entity.setLon(waypoint.lon());
                    entity.setType(waypoint.type());
                    entity.setRegion(waypoint.region());
                    waypointMapper.insert(entity);
                } else {
                    waypointMapper.update(null, new LambdaUpdateWrapper<WaypointEntity>()
                            .eq(WaypointEntity::getId, existing.getId())
                            .set(WaypointEntity::getLat, waypoint.lat())
                            .set(WaypointEntity::getLon, waypoint.lon())
                            .set(WaypointEntity::getType, waypoint.type())
                            .set(WaypointEntity::getRegion, waypoint.region()));
                }
            }
        }
        if (payload.airways() != null) {
            for (AirwayPayload airway : payload.airways()) {
                AirwayEntity existing = airwayMapper.selectOne(new LambdaQueryWrapper<AirwayEntity>()
                        .eq(AirwayEntity::getDesignator, airway.designator()));
                Long airwayId;
                if (existing == null) {
                    AirwayEntity entity = new AirwayEntity();
                    entity.setDesignator(airway.designator());
                    entity.setType(airway.type());
                    entity.setLowerFt(airway.lowerFt());
                    entity.setUpperFt(airway.upperFt());
                    airwayMapper.insert(entity);
                    airwayId = entity.getId();
                } else {
                    airwayId = existing.getId();
                    airwayMapper.update(null, new LambdaUpdateWrapper<AirwayEntity>()
                            .eq(AirwayEntity::getId, airwayId)
                            .set(AirwayEntity::getType, airway.type())
                            .set(AirwayEntity::getLowerFt, airway.lowerFt())
                            .set(AirwayEntity::getUpperFt, airway.upperFt()));
                }
                airwaySegmentMapper.delete(new LambdaQueryWrapper<AirwaySegmentEntity>()
                        .eq(AirwaySegmentEntity::getAirwayId, airwayId));
                if (airway.segments() != null) {
                    for (AirwaySegmentPayload segment : airway.segments()) {
                        AirwaySegmentEntity entity = new AirwaySegmentEntity();
                        entity.setAirwayId(airwayId);
                        entity.setSeq(segment.seq());
                        entity.setFromIdent(segment.fromIdent());
                        entity.setToIdent(segment.toIdent());
                        entity.setDistanceNm(segment.distanceNm());
                        entity.setRouteType(segment.routeType());
                        airwaySegmentMapper.insert(entity);
                    }
                }
            }
        }
    }

    private AirportPayload parseAirport(JsonNode node, int row, String base, Set<String> seenIcaos,
                                        List<AiracImportError> errors, boolean csv) {
        if (node == null || !node.isObject()) {
            addError(errors, row, base, "必须为对象");
            return null;
        }
        RowValidator v = new RowValidator(node, row, base, errors, csv);
        String icao = v.text("icao", true, 4, ICAO, "机场 ICAO 必须为 4 位大写字母");
        if (icao != null && !seenIcaos.add(icao)) {
            v.error("icao", "机场 ICAO 在文件中重复：" + icao);
        }
        String iata = v.text("iata", false, 3, IATA, "IATA 必须为 3 位大写字母");
        String name = v.text("name", true, 128, null, "机场名称不能为空且不超过 128 字符");
        String city = v.text("city", true, 64, null, "城市不能为空且不超过 64 字符");
        String country = v.text("country", true, 64, null, "国家不能为空且不超过 64 字符");
        BigDecimal lat = v.decimal("lat", true, -90, 90, "纬度必须在 -90..90 之间");
        BigDecimal lon = v.decimal("lon", true, -180, 180, "经度必须在 -180..180 之间");
        Integer elevationFt = v.integer("elevationFt", true, -1000, 20000, "标高必须在 -1000..20000 ft 之间");
        String tz = v.text("tz", false, 64, null, "时区不能超过 64 字符");
        List<RunwayPayload> runways = new ArrayList<>();
        JsonNode runwaysNode = node.get("runways");
        if (runwaysNode != null && !runwaysNode.isNull()) {
            if (!runwaysNode.isArray()) {
                v.error("runways", "runways 必须为数组");
            } else if (runwaysNode.size() > 20) {
                v.error("runways", "跑道数量不能超过 20");
            } else {
                Set<String> seenDesignators = new HashSet<>();
                for (int j = 0; j < runwaysNode.size(); j++) {
                    JsonNode runwayNode = runwaysNode.get(j);
                    String runwayBase = base + ".runways[" + (j + 1) + "]";
                    if (runwayNode == null || !runwayNode.isObject()) {
                        v.error("runways[" + (j + 1) + "]", "必须为对象");
                        continue;
                    }
                    RowValidator rv = new RowValidator(runwayNode, row, runwayBase, errors, csv);
                    String designator = rv.text("designator", true, 8, RUNWAY_DESIGNATOR,
                            "跑道编号必须为 1–8 位数字/大写字母/斜杠");
                    if (designator != null && !seenDesignators.add(designator)) {
                        rv.error("designator", "跑道编号不能重复：" + designator);
                    }
                    Integer lengthM = rv.integer("lengthM", true, 500, 6000, "跑道长度必须在 500..6000 m 之间");
                    BigDecimal headingDeg = rv.decimal("headingDeg", false, 0, 360,
                            "跑道航向必须在 0..360 之间");
                    String surface = rv.text("surface", false, 32, null, "道面不能超过 32 字符");
                    Boolean ils = rv.bool("ils", false, "ils 必须为布尔值");
                    if (rv.failed) {
                        v.markFailed();
                    } else {
                        runways.add(new RunwayPayload(designator, lengthM, headingDeg, surface,
                                Boolean.TRUE.equals(ils)));
                    }
                }
            }
        }
        if (v.failed) {
            return null;
        }
        return new AirportPayload(icao, iata, name, city, country, lat, lon, elevationFt, tz, runways);
    }

    private WaypointPayload parseWaypoint(JsonNode node, int row, String base, Set<String> seenIdents,
                                          List<AiracImportError> errors, boolean csv) {
        if (node == null || !node.isObject()) {
            addError(errors, row, base, "必须为对象");
            return null;
        }
        RowValidator v = new RowValidator(node, row, base, errors, csv);
        String ident = v.text("ident", true, 5, IDENT, "航路点识别码必须为 1–5 位大写字母或数字");
        if (ident != null && !seenIdents.add(ident)) {
            v.error("ident", "航路点识别码在文件中重复：" + ident);
        }
        BigDecimal lat = v.decimal("lat", true, -90, 90, "纬度必须在 -90..90 之间");
        BigDecimal lon = v.decimal("lon", true, -180, 180, "经度必须在 -180..180 之间");
        String type = v.text("type", false, 16, null, "航路点类型不能超过 16 字符");
        if (type == null) {
            type = "FIX";
        }
        String region = v.text("region", false, 32, null, "区域不能超过 32 字符");
        if (v.failed) {
            return null;
        }
        return new WaypointPayload(ident, lat, lon, type, region);
    }

    private AirwayPayload parseAirway(JsonNode node, int row, String base, Set<String> seenDesignators,
                                      List<AiracImportError> errors, boolean csv) {
        if (node == null || !node.isObject()) {
            addError(errors, row, base, "必须为对象");
            return null;
        }
        RowValidator v = new RowValidator(node, row, base, errors, csv);
        String designator = v.text("designator", true, 8, AIRWAY_DESIGNATOR,
                "航路代号必须为 1–8 位大写字母或数字");
        if (designator != null && !seenDesignators.add(designator)) {
            v.error("designator", "航路代号在文件中重复：" + designator);
        }
        String type = v.text("type", false, 16, null, "航路类型不能超过 16 字符");
        if (type == null) {
            type = "RNAV";
        }
        Integer lowerFt = v.integer("lowerFt", false, 0, 100000, "下限高度必须为 0..100000 的整数");
        Integer upperFt = v.integer("upperFt", false, 0, 100000, "上限高度必须为 0..100000 的整数");
        if (lowerFt != null && upperFt != null && lowerFt > upperFt) {
            v.error("lowerFt", "下限高度不能高于上限高度");
        }
        List<AirwaySegmentPayload> segments = new ArrayList<>();
        JsonNode segmentsNode = node.get("segments");
        if (segmentsNode == null || !segmentsNode.isArray() || segmentsNode.isEmpty()) {
            v.error("segments", "航路至少需要一个航段");
        } else if (segmentsNode.size() > 500) {
            v.error("segments", "航段数量不能超过 500");
        } else {
            Set<Integer> seqs = new HashSet<>();
            for (int j = 0; j < segmentsNode.size(); j++) {
                JsonNode segmentNode = segmentsNode.get(j);
                String segmentBase = base + ".segments[" + (j + 1) + "]";
                if (segmentNode == null || !segmentNode.isObject()) {
                    v.error("segments[" + (j + 1) + "]", "必须为对象");
                    continue;
                }
                RowValidator sv = new RowValidator(segmentNode, row, segmentBase, errors, csv);
                Integer seq = sv.integer("seq", true, 1, 100000, "航段序号必须 >= 1");
                if (seq != null && !seqs.add(seq)) {
                    sv.error("seq", "航段序号不能重复：" + seq);
                }
                String fromIdent = sv.text("fromIdent", true, 5, IDENT,
                        "航段起点必须为 1–5 位大写字母或数字");
                String toIdent = sv.text("toIdent", true, 5, IDENT,
                        "航段终点必须为 1–5 位大写字母或数字");
                BigDecimal distance = sv.decimal("distanceNm", true, 0, 100000, "航段距离必须大于 0");
                if (distance != null && distance.compareTo(BigDecimal.ZERO) <= 0) {
                    sv.error("distanceNm", "航段距离必须大于 0");
                }
                String routeType = sv.text("routeType", false, 16, null, "航路类型不能超过 16 字符");
                if (routeType == null) {
                    routeType = "RNAV";
                }
                if (sv.failed) {
                    v.markFailed();
                } else {
                    segments.add(new AirwaySegmentPayload(seq, fromIdent, toIdent, distance, routeType));
                }
            }
        }
        if (v.failed) {
            return null;
        }
        return new AirwayPayload(designator, type, lowerFt, upperFt, segments);
    }

    private NavdataCycleEntity findCycleByCode(String code) {
        return cycleMapper.selectOne(new LambdaQueryWrapper<NavdataCycleEntity>()
                .eq(NavdataCycleEntity::getAiracCode, code));
    }

    private AiracCycleSummary toSummary(NavdataCycleEntity entity) {
        AiracCycleSummary summary = new AiracCycleSummary();
        summary.setId(PublicId.encode("cy", entity.getId()));
        summary.setAiracCode(entity.getAiracCode());
        summary.setEffectiveFrom(entity.getEffectiveFrom());
        summary.setEffectiveTo(entity.getEffectiveTo());
        summary.setStatus(AiracCycleSummary.StatusEnum.fromValue(entity.getStatus()));
        if (entity.getPublishedAt() != null) {
            summary.setPublishedAt(entity.getPublishedAt());
        }
        summary.setAirports(toInt(entity.getAirportCount()));
        summary.setAirways(toInt(entity.getAirwayCount()));
        summary.setWaypoints(toInt(entity.getWaypointCount()));
        return summary;
    }

    private AiracImportJob toJob(AiracImportJobEntity entity, List<AiracImportError> errors) {
        AiracImportJob job = new AiracImportJob();
        job.setId(PublicId.encode("imp", entity.getId()));
        job.setAiracCode(entity.getAiracCode());
        job.setEffectiveFrom(entity.getEffectiveFrom());
        job.setEffectiveTo(entity.getEffectiveTo());
        job.setStatus(AiracImportJob.StatusEnum.fromValue(entity.getStatus()));
        job.setProcessed(toInt(entity.getProcessed()));
        job.setFailed(toInt(entity.getFailed()));
        job.setErrors(errors);
        job.setCreatedAt(entity.getCreatedAt());
        return job;
    }

    private String writeErrors(List<AiracImportError> errors) {
        try {
            return objectMapper.writeValueAsString(errors);
        } catch (JsonProcessingException ex) {
            return "[]";
        }
    }

    private List<AiracImportError> readErrors(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<AiracImportError>>() {
            });
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private static void addError(List<AiracImportError> errors, int row, String field, String message) {
        if (errors.size() >= MAX_ERRORS) {
            return;
        }
        errors.add(new AiracImportError()
                .row(row)
                .field(field)
                .message(truncate(message, 200)));
    }

    private static String summarize(String message) {
        return message == null ? "格式错误" : truncate(message, 160);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static int toInt(Long value) {
        return value == null ? 0 : value > Integer.MAX_VALUE ? Integer.MAX_VALUE : value.intValue();
    }

    private static int toInt(Integer value) {
        return value == null ? 0 : value;
    }

    private static final class RowValidator {
        private final JsonNode node;
        private final int row;
        private final String base;
        private final List<AiracImportError> errors;
        private final boolean csv;
        private boolean failed;

        private RowValidator(JsonNode node, int row, String base, List<AiracImportError> errors,
                             boolean csv) {
            this.node = node;
            this.row = row;
            this.base = base;
            this.errors = errors;
            this.csv = csv;
        }

        boolean failed() {
            return failed;
        }

        void error(String field, String message) {
            failed = true;
            addError(errors, row, base + "." + field, message);
        }

        void markFailed() {
            failed = true;
        }

        String text(String field, boolean required, int maxLength, Pattern pattern, String message) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                if (required) {
                    error(field, message);
                }
                return null;
            }
            if (!value.isTextual()) {
                error(field, message);
                return null;
            }
            String normalized = value.asText().trim();
            if (normalized.isEmpty()) {
                if (required) {
                    error(field, message);
                }
                return null;
            }
            if (normalized.length() > maxLength || (pattern != null && !pattern.matcher(normalized).matches())) {
                error(field, message);
                return null;
            }
            return normalized;
        }

        BigDecimal decimal(String field, boolean required, int min, int max, String message) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                if (required) {
                    error(field, message);
                }
                return null;
            }
            BigDecimal result;
            if (value.isNumber()) {
                result = value.decimalValue();
            } else if (csv && value.isTextual()) {
                try {
                    result = new BigDecimal(value.asText().trim());
                } catch (NumberFormatException ex) {
                    error(field, message);
                    return null;
                }
            } else {
                error(field, message);
                return null;
            }
            if (result.compareTo(BigDecimal.valueOf(min)) < 0 || result.compareTo(BigDecimal.valueOf(max)) > 0) {
                error(field, message);
                return null;
            }
            return result;
        }

        Integer integer(String field, boolean required, int min, int max, String message) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                if (required) {
                    error(field, message);
                }
                return null;
            }
            long raw;
            if (value.isIntegralNumber()) {
                raw = value.longValue();
            } else if (csv && value.isTextual()) {
                try {
                    raw = Long.parseLong(value.asText().trim());
                } catch (NumberFormatException ex) {
                    error(field, message);
                    return null;
                }
            } else {
                error(field, message);
                return null;
            }
            if (raw < min || raw > max) {
                error(field, message);
                return null;
            }
            return (int) raw;
        }

        Boolean bool(String field, boolean required, String message) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                if (required) {
                    error(field, message);
                }
                return null;
            }
            if (value.isBoolean()) {
                return value.booleanValue();
            }
            if (csv && value.isTextual()) {
                String text = value.asText().trim();
                if ("true".equalsIgnoreCase(text)) {
                    return true;
                }
                if ("false".equalsIgnoreCase(text)) {
                    return false;
                }
            }
            error(field, message);
            return null;
        }
    }

    private record ParsedData(List<AirportPayload> airports, List<WaypointPayload> waypoints,
                              List<AirwayPayload> airways, int processed, int failed) {
    }

    private record ParsedCsvRow(int number, List<String> cells) {
    }

    private record CsvRow(int number, JsonNode node) {
    }

    private record CsvTable(List<CsvRow> rows) {
    }

    private static final class AirwayBuilder {
        private final String designator;
        private final String type;
        private final Integer lowerFt;
        private final Integer upperFt;
        private final int row;
        private final boolean valid;
        private final List<AirwaySegmentPayload> segments = new ArrayList<>();

        private AirwayBuilder(String designator, String type, Integer lowerFt, Integer upperFt,
                              int row, boolean valid) {
            this.designator = designator;
            this.type = type;
            this.lowerFt = lowerFt;
            this.upperFt = upperFt;
            this.row = row;
            this.valid = valid;
        }
    }

    private static final class CsvFormatException extends RuntimeException {
        private final int row;

        private CsvFormatException(int row, String message) {
            super(message);
            this.row = row;
        }
    }

    public record StoredPayload(List<AirportPayload> airports, List<WaypointPayload> waypoints,
                                List<AirwayPayload> airways) {
    }

    public record AirportPayload(String icao, String iata, String name, String city, String country,
                                 BigDecimal lat, BigDecimal lon, Integer elevationFt, String tz,
                                 List<RunwayPayload> runways) {
    }

    public record RunwayPayload(String designator, Integer lengthM, BigDecimal headingDeg, String surface,
                                boolean ils) {
    }

    public record WaypointPayload(String ident, BigDecimal lat, BigDecimal lon, String type, String region) {
    }

    public record AirwayPayload(String designator, String type, Integer lowerFt, Integer upperFt,
                                List<AirwaySegmentPayload> segments) {
    }

    public record AirwaySegmentPayload(int seq, String fromIdent, String toIdent, BigDecimal distanceNm,
                                       String routeType) {
    }
}
