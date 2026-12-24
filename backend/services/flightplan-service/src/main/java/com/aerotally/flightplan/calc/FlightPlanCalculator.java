package com.aerotally.flightplan.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure demo calculation engine implementing docs/project-design.md §6.2.
 *
 * <p>No I/O and no framework dependencies. All intermediate values use BigDecimal with 6
 * decimals and HALF_UP; external distance/speed/time use 1 decimal (summary minutes are
 * whole minutes) and fuel/weight are whole kilograms.
 */
public class FlightPlanCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal SIXTY = new BigDecimal("60");
    private static final BigDecimal FIVE = new BigDecimal("5");
    private static final BigDecimal FIVE_HUNDRED = new BigDecimal("500");
    private static final BigDecimal CI_BASE = new BigDecimal("30");
    private static final BigDecimal CI_FACTOR = new BigDecimal("0.001");
    private static final BigDecimal TAS_MIN_FACTOR = new BigDecimal("0.9");
    private static final BigDecimal TAS_MAX_FACTOR = new BigDecimal("1.1");
    private static final BigDecimal MIN_GROUND_SPEED_KT = new BigDecimal("50");
    private static final BigDecimal DEFAULT_ALTERNATE_RADIUS_NM = new BigDecimal("200");
    private static final BigDecimal MAX_PAYLOAD_KG = new BigDecimal("1000000");
    private static final BigDecimal MAX_EXTRA_FUEL_KG = new BigDecimal("100000");
    private static final BigDecimal DISTANCE_WEIGHT = new BigDecimal("0.7");
    private static final BigDecimal WEATHER_WEIGHT = new BigDecimal("0.3");
    private static final BigDecimal ETOPS_DIVERSION_SPEED_FACTOR = new BigDecimal("0.85");
    private static final BigDecimal ETOPS_SAMPLE_STEP_NM = new BigDecimal("50");
    private static final int MIN_ETOPS_MINUTES = 60;
    private static final int MAX_ETOPS_MINUTES = 370;
    private static final int ETOPS_ALTERNATE_LIMIT = 5;

    private static final Pattern AIRWAY_TOKEN = Pattern.compile("^[A-Z]{1,2}[0-9]{1,3}$");
    private static final Pattern POINT_TOKEN = Pattern.compile("^[A-Z0-9]{2,5}$");
    private static final Pattern ICAO = Pattern.compile("^[A-Z]{4}$");

    private static final int INTERMEDIATE_SCALE = 6;
    private static final int DISTANCE_SCALE = 1;
    private static final int SPEED_SCALE = 1;
    private static final int TIME_SCALE = 1;
    private static final int SCORE_SCALE = 4;

    public CalculationResult calculate(CalculationInput input, CalculationContext context) {
        validate(input, context);

        BigDecimal tasUsed = effectiveTas(context.aircraftType().tasKt(), input.costIndex());
        List<Warning> warnings = new ArrayList<>();
        warnings.add(Warning.demo());

        Map<String, Coordinates> coordinates = new HashMap<>();
        context.airports().forEach((icao, airport) -> coordinates.put(icao, airport.coordinates()));
        context.routePoints().forEach((ident, point) -> coordinates.put(ident, point.coordinates()));
        coordinates.put(context.origin().icao(), context.origin().coordinates());
        coordinates.put(context.destination().icao(), context.destination().coordinates());

        List<PlannedEdge> edges = planEdges(input, context, coordinates, warnings);
        List<LegResult> legs = new ArrayList<>(edges.size());
        List<BigDecimal> legMinutesRaw = new ArrayList<>(edges.size());
        BigDecimal totalDistanceRaw = BigDecimal.ZERO;
        BigDecimal tripFuelRaw = BigDecimal.ZERO;
        BigDecimal flightMinutesRaw = BigDecimal.ZERO;
        int seq = 1;
        for (PlannedEdge edge : edges) {
            Coordinates from = coordinates.get(edge.from());
            Coordinates to = coordinates.get(edge.to());
            BigDecimal trueCourseRaw = decimal(GeoMath.initialCourseDeg(from, to))
                    .setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
            Wind requestedWind = context.winds().getOrDefault(edge.from(), Wind.CALM);
            SegmentPerformance performance = performance(
                    edge.distanceNm(), trueCourseRaw, tasUsed, context.aircraftType().fuelFlowKgH(),
                    requestedWind, warnings);
            legs.add(new LegResult(
                    seq++,
                    edge.from(),
                    edge.to(),
                    edge.airway(),
                    scale(edge.distanceNm(), DISTANCE_SCALE),
                    scale(trueCourseRaw, DISTANCE_SCALE),
                    performance.wind().directionDeg(),
                    performance.wind().speedKt(),
                    scale(performance.groundSpeedKt(), SPEED_SCALE),
                    scale(performance.timeMinRaw(), TIME_SCALE),
                    roundKg(performance.fuelRawKg()),
                    input.cruiseAltitudeFt()));
            legMinutesRaw.add(performance.timeMinRaw());
            totalDistanceRaw = totalDistanceRaw.add(edge.distanceNm());
            tripFuelRaw = tripFuelRaw.add(performance.fuelRawKg());
            flightMinutesRaw = flightMinutesRaw.add(performance.timeMinRaw());
        }
        List<TrajectoryPoint> trajectory = buildTrajectory(input, context, legs, legMinutesRaw, coordinates);
        EtopsResult etops = evaluateEtops(input, context, coordinates, legs, legMinutesRaw, tasUsed, warnings);

        BigDecimal alternateRadius = input.alternateRadiusNm() == null
                ? DEFAULT_ALTERNATE_RADIUS_NM : input.alternateRadiusNm();
        AlternateSelection alternateSelection = selectAlternates(input, context, alternateRadius, warnings);
        BigDecimal alternateFuelRaw = alternateSelection.selected() == null
                ? BigDecimal.ZERO
                : context.aircraftType().fuelFlowKgH()
                .multiply(alternateSelection.selected().distanceRaw())
                .divide(tasUsed, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);

        FuelBreakdown fuel = fuel(context, input, tripFuelRaw, alternateFuelRaw);
        WeightResult weight = weight(context, input, fuel, warnings);

        if (context.weatherStale()) {
            addWarningOnce(warnings, new Warning(Warning.WEATHER_STALE, "气象数据已过期，结果仅作演示", WarningSeverity.WARNING));
        }
        if (context.notamUnavailable()) {
            addWarningOnce(warnings, new Warning(Warning.NOTAM_UNAVAILABLE, "NOTAM 数据暂不可用", WarningSeverity.WARNING));
        }

        int flightTimeMin = flightMinutesRaw.setScale(0, RoundingMode.HALF_UP).intValue();
        int blockTimeMin = flightTimeMin + context.fuelPolicy().taxiMin();
        CalculationSummary summary = new CalculationSummary(
                scale(totalDistanceRaw, DISTANCE_SCALE),
                flightTimeMin,
                blockTimeMin,
                fuel.takeoffFuelKg(),
                fuel.tripKg(),
                fuel.landingFuelKg());

        return new CalculationResult(summary, fuel, weight, legs, trajectory, etops,
                alternateSelection.topThree(), warnings);
    }

    private void validate(CalculationInput input, CalculationContext context) {
        if (input == null || context == null) {
            throw new CalculationValidationException("request", "计算输入不能为空");
        }
        if (input.origin() == null || !ICAO.matcher(input.origin()).matches()) {
            throw new CalculationValidationException("origin", "起飞机场必须为 4 位 ICAO 代码");
        }
        if (input.destination() == null || !ICAO.matcher(input.destination()).matches()) {
            throw new CalculationValidationException("destination", "降落机场必须为 4 位 ICAO 代码");
        }
        if (input.origin().equals(input.destination())) {
            throw new CalculationValidationException("destination", "起降机场不能相同");
        }
        if (input.payloadKg() < 0 || BigDecimal.valueOf(input.payloadKg()).compareTo(MAX_PAYLOAD_KG) > 0) {
            throw new CalculationValidationException("payloadKg", "业载必须在 0..1,000,000 kg 之间");
        }
        if (input.costIndex() == null
                || input.costIndex().compareTo(BigDecimal.ZERO) < 0
                || input.costIndex().compareTo(new BigDecimal("999")) > 0) {
            throw new CalculationValidationException("costIndex", "成本指数必须在 0..999 之间");
        }
        if (input.cruiseAltitudeFt() < 5000 || input.cruiseAltitudeFt() > 45000
                || input.cruiseAltitudeFt() % 1000 != 0) {
            throw new CalculationValidationException("cruiseAltitudeFt", "巡航高度必须在 5,000..45,000 ft 之间且步长为 1,000");
        }
        if (input.extraFuelKg() < 0 || BigDecimal.valueOf(input.extraFuelKg()).compareTo(MAX_EXTRA_FUEL_KG) > 0) {
            throw new CalculationValidationException("extraFuelKg", "额外油量必须在 0..100,000 kg 之间");
        }
        if (input.alternateRadiusNm() != null
                && (input.alternateRadiusNm().compareTo(new BigDecimal("50")) < 0
                || input.alternateRadiusNm().compareTo(FIVE_HUNDRED) > 0)) {
            throw new CalculationValidationException("alternateRadiusNm", "备降半径必须在 50..500 NM 之间");
        }
        if (input.etdUtc() == null) {
            throw new CalculationValidationException("etdUtc", "预计起飞时间不能为空");
        }
        if (input.etopsMinutes() != 0
                && (input.etopsMinutes() < MIN_ETOPS_MINUTES || input.etopsMinutes() > MAX_ETOPS_MINUTES)) {
            throw new CalculationValidationException("etopsMinutes", "ETOPS 改航时间须为 0（关闭）或 60–370 分钟");
        }
        if (input.routeMode() == null) {
            throw new CalculationValidationException("routeMode", "航路模式不能为空");
        }
        if (context.origin() == null || !input.origin().equals(context.origin().icao())) {
            throw new CalculationValidationException("origin", "起飞机场数据缺失");
        }
        if (context.destination() == null || !input.destination().equals(context.destination().icao())) {
            throw new CalculationValidationException("destination", "降落机场数据缺失");
        }
        if (context.aircraftType() == null || !input.aircraftType().equals(context.aircraftType().id())) {
            throw new CalculationValidationException("aircraftType", "机型不存在");
        }
        if (context.fuelPolicy() == null || !input.fuelPolicyId().equals(context.fuelPolicy().id())) {
            throw new CalculationValidationException("fuelPolicyId", "燃油政策不存在");
        }
        if (context.aircraftType().tasKt() == null || context.aircraftType().tasKt().signum() <= 0
                || context.aircraftType().fuelFlowKgH() == null) {
            throw new CalculationValidationException("aircraftType", "机型性能参数不完整");
        }
        if (context.fuelPolicy().taxiMin() < 0 || context.fuelPolicy().taxiMin() > 60) {
            throw new CalculationValidationException("fuelPolicyId", "滑行时间必须在 0..60 分钟之间");
        }
    }

    private BigDecimal effectiveTas(BigDecimal tasKt, BigDecimal costIndex) {
        BigDecimal factor = BigDecimal.ONE.add(
                costIndex.subtract(CI_BASE).multiply(CI_FACTOR));
        BigDecimal adjusted = tasKt.multiply(factor);
        BigDecimal min = tasKt.multiply(TAS_MIN_FACTOR);
        BigDecimal max = tasKt.multiply(TAS_MAX_FACTOR);
        return adjusted.max(min).min(max).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    }

    private List<PlannedEdge> planEdges(CalculationInput input,
                                        CalculationContext context,
                                        Map<String, Coordinates> coordinates,
                                        List<Warning> warnings) {
        if (input.routeMode() == RouteMode.GREAT_CIRCLE) {
            BigDecimal distance = greatCircle(context.origin().coordinates(), context.destination().coordinates());
            return List.of(new PlannedEdge(context.origin().icao(), context.destination().icao(), null, distance));
        }
        if (input.routeText() == null || input.routeText().isBlank()) {
            throw new CalculationValidationException("routeText", "AIRWAY 模式必须填写航路");
        }
        String[] tokens = input.routeText().trim().toUpperCase(Locale.ROOT).split("\\s+");
        if (tokens.length < 2) {
            throw new CalculationValidationException("routeText", "航路必须以起飞机场开始、降落机场结束");
        }
        if (!tokens[0].equals(context.origin().icao())) {
            throw new CalculationValidationException("routeText", "航路必须从起飞机场开始");
        }
        if (!tokens[tokens.length - 1].equals(context.destination().icao())) {
            throw new CalculationValidationException("routeText", "航路必须以降落机场结束");
        }

        List<PlannedEdge> edges = new ArrayList<>();
        String current = tokens[0];
        String pendingAirway = null;
        boolean afterPoint = true;
        for (int i = 1; i < tokens.length; i++) {
            String token = tokens[i];
            if (AIRWAY_TOKEN.matcher(token).matches()) {
                if (!afterPoint) {
                    throw new CalculationValidationException("routeText", "两个航路点之间最多一个航路代号");
                }
                if (i == tokens.length - 1) {
                    throw new CalculationValidationException("routeText", "航路代号后必须跟航路点或机场");
                }
                pendingAirway = token;
                afterPoint = false;
            } else if (POINT_TOKEN.matcher(token).matches()) {
                if (!coordinates.containsKey(token)) {
                    throw new CalculationValidationException("routeText", "未知航路点或机场: " + token);
                }
                BigDecimal distance = null;
                final String fromIdent = current;
                final String toIdent = token;
                final String airwayDesignator = pendingAirway;
                if (airwayDesignator != null) {
                    Airway airway = context.airways().get(airwayDesignator);
                    if (airway != null) {
                        distance = airway.segments().stream()
                                .filter(segment -> segment.fromIdent().equals(fromIdent)
                                        && segment.toIdent().equals(toIdent))
                                .map(AirwaySegment::distanceNm)
                                .findFirst()
                                .orElse(null);
                    }
                    if (distance == null) {
                        addWarningOnce(warnings, new Warning(
                                Warning.ROUTE_SEGMENT_DIRECT,
                                "航路 " + airwayDesignator + " 在 " + fromIdent + "→" + toIdent + " 无可用航段数据，已按大圆直飞计算",
                                WarningSeverity.WARNING));
                    }
                }
                if (distance == null) {
                    distance = greatCircle(coordinates.get(fromIdent), coordinates.get(toIdent));
                }
                edges.add(new PlannedEdge(fromIdent, toIdent, airwayDesignator,
                        distance.setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP)));
                current = token;
                pendingAirway = null;
                afterPoint = true;
            } else {
                throw new CalculationValidationException("routeText", "无效航路 token: " + token);
            }
        }
        if (edges.isEmpty()) {
            throw new CalculationValidationException("routeText", "航路至少需要一个航段");
        }
        return edges;
    }

    private BigDecimal greatCircle(Coordinates from, Coordinates to) {
        return decimal(GeoMath.distanceNm(from, to)).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    }

    private SegmentPerformance performance(BigDecimal distanceNm,
                                           BigDecimal trueCourseRaw,
                                           BigDecimal tasUsed,
                                           BigDecimal fuelFlowKgH,
                                           Wind requestedWind,
                                           List<Warning> warnings) {
        Wind effectiveWind = Wind.CALM;
        BigDecimal groundSpeed = tasUsed;
        if (requestedWind != null && requestedWind.speedKt() > 0) {
            double delta = Math.toRadians(normalizeDegrees(requestedWind.directionDeg() - trueCourseRaw.doubleValue()));
            double tas = tasUsed.doubleValue();
            double windSpeed = requestedWind.speedKt();
            double x = windSpeed * Math.sin(delta) / tas;
            if (Math.abs(x) > 1.0d) {
                addWarningOnce(warnings, new Warning(
                        Warning.WIND_UNREALISTIC, "部分航段风速参数异常，已按静风计算", WarningSeverity.WARNING));
            } else {
                double wca = Math.asin(x);
                double gs = tas * Math.cos(wca) - windSpeed * Math.cos(delta);
                if (gs < MIN_GROUND_SPEED_KT.doubleValue()) {
                    addWarningOnce(warnings, new Warning(
                            Warning.WIND_UNREALISTIC, "部分航段风速参数异常，已按静风计算", WarningSeverity.WARNING));
                } else {
                    groundSpeed = decimal(gs).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
                    effectiveWind = requestedWind;
                }
            }
        }
        BigDecimal timeH = distanceNm.divide(groundSpeed, 12, RoundingMode.HALF_UP);
        BigDecimal timeMin = timeH.multiply(SIXTY).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
        BigDecimal fuelKg = fuelFlowKgH.multiply(timeH).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
        return new SegmentPerformance(effectiveWind, groundSpeed, timeMin, fuelKg);
    }

    private AlternateSelection selectAlternates(CalculationInput input,
                                               CalculationContext context,
                                               BigDecimal radiusNm,
                                               List<Warning> warnings) {
        Map<String, Airport> allAirports = new HashMap<>(context.airports());
        allAirports.put(context.origin().icao(), context.origin());
        allAirports.put(context.destination().icao(), context.destination());

        Coordinates destination = context.destination().coordinates();
        int requiredRunwayM = context.aircraftType().runwayLenM();
        List<ScoredAlternate> candidates = new ArrayList<>();
        for (Airport airport : allAirports.values()) {
            if (airport.icao().equals(context.origin().icao())
                    || airport.icao().equals(context.destination().icao())) {
                continue;
            }
            BigDecimal distance = greatCircle(destination, airport.coordinates());
            if (distance.compareTo(radiusNm) > 0) {
                continue;
            }
            if (longestRunway(airport).lengthM() < requiredRunwayM) {
                continue;
            }
            boolean weatherOk = Boolean.TRUE.equals(context.weatherOk().get(airport.icao()));
            BigDecimal ratio = distance.divide(radiusNm, 12, RoundingMode.HALF_UP);
            BigDecimal score = DISTANCE_WEIGHT.multiply(BigDecimal.ONE.subtract(ratio))
                    .add(WEATHER_WEIGHT.multiply(weatherOk ? BigDecimal.ONE : BigDecimal.ZERO))
                    .setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
            candidates.add(new ScoredAlternate(airport, distance, weatherOk, score));
        }
        candidates.sort(Comparator
                .comparing(ScoredAlternate::score).reversed()
                .thenComparing(ScoredAlternate::distanceRaw)
                .thenComparing(candidate -> candidate.airport().icao()));

        ScoredAlternate selected = null;
        if (input.alternateIcao() != null && !input.alternateIcao().isBlank()) {
            String requested = input.alternateIcao().trim().toUpperCase(Locale.ROOT);
            selected = candidates.stream()
                    .filter(candidate -> candidate.airport().icao().equals(requested))
                    .findFirst()
                    .orElseThrow(() -> new CalculationValidationException(
                            "alternateIcao", "指定备降机场不在可用候选内"));
        } else if (!candidates.isEmpty()) {
            selected = candidates.get(0);
        }
        if (candidates.isEmpty()) {
            addWarningOnce(warnings, new Warning(
                    Warning.ALTERNATE_NONE, "备降半径内无满足跑道条件的备降机场", WarningSeverity.WARNING));
        }

        List<AlternateResult> topThree = new ArrayList<>();
        for (int i = 0; i < Math.min(3, candidates.size()); i++) {
            ScoredAlternate candidate = candidates.get(i);
            topThree.add(new AlternateResult(
                    i + 1,
                    candidate.airport().icao(),
                    candidate.airport().name(),
                    scale(candidate.distanceRaw(), DISTANCE_SCALE),
                    candidate.weatherOk(),
                    scale(candidate.score(), SCORE_SCALE),
                    candidate.weatherOk() ? "天气可用，距离较近" : "天气不可用"));
        }
        return new AlternateSelection(selected, topThree);
    }

    private FuelBreakdown fuel(CalculationContext context,
                               CalculationInput input,
                               BigDecimal tripFuelRaw,
                               BigDecimal alternateFuelRaw) {
        FuelPolicy policy = context.fuelPolicy();
        BigDecimal holdingFlow = policy.holdingFlowKgH();
        BigDecimal contingencyRaw = policy.contingencyPct()
                .multiply(tripFuelRaw)
                .divide(HUNDRED, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
        BigDecimal holdingFiveMinRaw = holdingFlow.multiply(FIVE).divide(SIXTY, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
        contingencyRaw = contingencyRaw.max(holdingFiveMinRaw);
        BigDecimal finalReserveRaw = holdingFlow.multiply(BigDecimal.valueOf(policy.finalReserveMin()))
                .divide(SIXTY, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);

        long taxi = roundKg(policy.taxiKg());
        long trip = roundKg(tripFuelRaw);
        long contingency = roundKg(contingencyRaw);
        long alternate = roundKg(alternateFuelRaw);
        long finalReserve = roundKg(finalReserveRaw);
        long extra = input.extraFuelKg();
        long tankering = 0L;
        long takeoff = taxi + trip + contingency + alternate + finalReserve + extra + tankering;
        long landing = takeoff - taxi - trip;
        return new FuelBreakdown(taxi, trip, contingency, alternate, finalReserve, extra, tankering, takeoff, landing);
    }

    private WeightResult weight(CalculationContext context,
                                CalculationInput input,
                                FuelBreakdown fuel,
                                List<Warning> warnings) {
        AircraftType aircraft = context.aircraftType();
        long zfw = aircraft.dowKg() + input.payloadKg();
        long tow = zfw + fuel.takeoffFuelKg();
        long lw = tow - fuel.tripKg();
        Runway takeoffRunway = longestRunway(context.origin());
        Runway landingRunway = longestRunway(context.destination());
        int requiredRunwayM = aircraft.runwayLenM();

        String limiting = null;
        if (zfw > aircraft.mzfwKg()) {
            limiting = "ZFW";
        } else if (tow > aircraft.mtowKg()) {
            limiting = "MTOW";
        } else if (lw > aircraft.mlwKg()) {
            limiting = "MLW";
        } else if (fuel.takeoffFuelKg() > aircraft.maxFuelKg()) {
            limiting = "MAX_FUEL";
        } else if (takeoffRunway.lengthM() < requiredRunwayM || landingRunway.lengthM() < requiredRunwayM) {
            limiting = "RUNWAY";
        }

        long maxPayload;
        if ("ZFW".equals(limiting)) {
            maxPayload = Math.max(0L, aircraft.mzfwKg() - aircraft.dowKg());
        } else if ("MTOW".equals(limiting)) {
            maxPayload = Math.max(0L, aircraft.mtowKg() - fuel.takeoffFuelKg() - aircraft.dowKg());
        } else if ("MLW".equals(limiting)) {
            maxPayload = Math.max(0L, aircraft.mlwKg() + fuel.tripKg() - fuel.takeoffFuelKg() - aircraft.dowKg());
        } else if ("MAX_FUEL".equals(limiting) || "RUNWAY".equals(limiting)) {
            // Fuel load and runway length do not depend on payload in this demo model.
            maxPayload = 0L;
        } else {
            long zfwLimit = aircraft.mzfwKg() - aircraft.dowKg();
            long mtowLimit = aircraft.mtowKg() - fuel.takeoffFuelKg() - aircraft.dowKg();
            long mlwLimit = aircraft.mlwKg() + fuel.tripKg() - fuel.takeoffFuelKg() - aircraft.dowKg();
            maxPayload = Math.max(0L, Math.min(zfwLimit, Math.min(mtowLimit, mlwLimit)));
        }

        boolean limitsOk = limiting == null;
        if (!limitsOk) {
            addWarningOnce(warnings, new Warning(
                    Warning.WEIGHT_LIMIT_EXCEEDED,
                    "重量或跑道限制超限，限重因素: " + limiting,
                    WarningSeverity.ERROR));
        }
        return new WeightResult(
                aircraft.dowKg(),
                zfw,
                tow,
                lw,
                aircraft.mtowKg(),
                aircraft.mlwKg(),
                aircraft.mzfwKg(),
                aircraft.maxFuelKg(),
                null,
                WeightResult.CG_NOT_COMPUTED,
                limitsOk,
                limiting,
                maxPayload,
                takeoffRunway.designator(),
                landingRunway.designator(),
                takeoffRunway.lengthM(),
                landingRunway.lengthM(),
                requiredRunwayM);
    }

    private List<TrajectoryPoint> buildTrajectory(CalculationInput input,
                                                  CalculationContext context,
                                                  List<LegResult> legs,
                                                  List<BigDecimal> legMinutesRaw,
                                                  Map<String, Coordinates> coordinates) {
        Instant etd = input.etdUtc();
        Coordinates origin = context.origin().coordinates();
        List<TrajectoryPoint> trajectory = new ArrayList<>(legs.size() + 1);
        trajectory.add(new TrajectoryPoint(
                1,
                context.origin().icao(),
                origin.lat(),
                origin.lon(),
                etd,
                scale(BigDecimal.ZERO, TIME_SCALE),
                0,
                TrajectoryPoint.Phase.ORIGIN));
        BigDecimal cumulativeRaw = BigDecimal.ZERO;
        int pointSeq = 2;
        for (int i = 0; i < legs.size(); i++) {
            LegResult leg = legs.get(i);
            cumulativeRaw = cumulativeRaw.add(legMinutesRaw.get(i));
            Coordinates point = coordinates.get(leg.to());
            boolean last = i == legs.size() - 1;
            trajectory.add(new TrajectoryPoint(
                    pointSeq++,
                    leg.to(),
                    point.lat(),
                    point.lon(),
                    etd.plusSeconds(minutesToSeconds(cumulativeRaw)),
                    scale(cumulativeRaw, TIME_SCALE),
                    last ? 0 : input.cruiseAltitudeFt(),
                    last ? TrajectoryPoint.Phase.DESTINATION : TrajectoryPoint.Phase.ENROUTE));
        }
        return trajectory;
    }

    private EtopsResult evaluateEtops(CalculationInput input,
                                      CalculationContext context,
                                      Map<String, Coordinates> coordinates,
                                      List<LegResult> legs,
                                      List<BigDecimal> legMinutesRaw,
                                      BigDecimal tasUsed,
                                      List<Warning> warnings) {
        BigDecimal diversionSpeed = scale(tasUsed.multiply(ETOPS_DIVERSION_SPEED_FACTOR), SPEED_SCALE);
        int rule = input.etopsMinutes();
        if (rule == 0) {
            return new EtopsResult(false, 0, diversionSpeed, scale(BigDecimal.ZERO, DISTANCE_SCALE),
                    null, null, true, 0, null, List.of());
        }
        BigDecimal radiusRaw = diversionSpeed.multiply(BigDecimal.valueOf(rule))
                .divide(SIXTY, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);

        Map<String, Airport> allAirports = new HashMap<>(context.airports());
        allAirports.put(context.origin().icao(), context.origin());
        allAirports.put(context.destination().icao(), context.destination());
        int requiredRunwayM = context.aircraftType().runwayLenM();
        List<Airport> suitable = allAirports.values().stream()
                .filter(airport -> longestRunway(airport).lengthM() >= requiredRunwayM)
                .sorted(Comparator.comparing(Airport::icao))
                .toList();
        if (suitable.isEmpty()) {
            addWarningOnce(warnings, new Warning(
                    Warning.ETOPS_LIMIT_EXCEEDED,
                    "ETOPS 评估失败：无满足跑道要求的备降机场",
                    WarningSeverity.ERROR));
            return new EtopsResult(true, rule, diversionSpeed, scale(radiusRaw, DISTANCE_SCALE),
                    null, null, false, 0, null, List.of());
        }

        Map<String, BigDecimal> minDistanceByAirport = new HashMap<>();
        BigDecimal maxNearestDistance = null;
        EtopsSample critical = null;
        BigDecimal elapsedBeforeLeg = BigDecimal.ZERO;
        for (int i = 0; i < legs.size(); i++) {
            LegResult leg = legs.get(i);
            BigDecimal legTime = legMinutesRaw.get(i);
            Coordinates from = coordinates.get(leg.from());
            Coordinates to = coordinates.get(leg.to());
            BigDecimal geometryDistance = greatCircle(from, to);
            int steps = geometryDistance.compareTo(ETOPS_SAMPLE_STEP_NM) <= 0
                    ? 1
                    : geometryDistance.divide(ETOPS_SAMPLE_STEP_NM, 0, RoundingMode.CEILING).intValue();
            int start = i == 0 ? 0 : 1;
            for (int s = start; s <= steps; s++) {
                BigDecimal fraction = BigDecimal.valueOf(s)
                        .divide(BigDecimal.valueOf(steps), INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
                Coordinates sample = interpolate(from, to, fraction);
                BigDecimal sampleElapsed = elapsedBeforeLeg.add(legTime.multiply(fraction))
                        .setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
                Airport nearest = null;
                BigDecimal nearestDistance = null;
                for (Airport airport : suitable) {
                    BigDecimal distance = greatCircle(sample, airport.coordinates());
                    if (nearestDistance == null || distance.compareTo(nearestDistance) < 0
                            || (distance.compareTo(nearestDistance) == 0
                            && airport.icao().compareTo(nearest.icao()) < 0)) {
                        nearest = airport;
                        nearestDistance = distance;
                    }
                    BigDecimal previous = minDistanceByAirport.get(airport.icao());
                    if (previous == null || distance.compareTo(previous) < 0) {
                        minDistanceByAirport.put(airport.icao(), distance);
                    }
                }
                if (maxNearestDistance == null || nearestDistance.compareTo(maxNearestDistance) > 0) {
                    maxNearestDistance = nearestDistance;
                    critical = new EtopsSample(sample, sampleElapsed, nearest, nearestDistance);
                }
            }
            elapsedBeforeLeg = elapsedBeforeLeg.add(legTime);
        }

        BigDecimal maxTime = diversionTimeMin(maxNearestDistance, diversionSpeed);
        boolean withinLimit = maxNearestDistance.compareTo(radiusRaw) <= 0;
        if (!withinLimit) {
            addWarningOnce(warnings, new Warning(
                    Warning.ETOPS_LIMIT_EXCEEDED,
                    "ETOPS 改航时间超限：最大改航时间 " + maxTime.toPlainString()
                            + " 分钟，超过限制 " + rule + " 分钟",
                    WarningSeverity.ERROR));
        }

        EtopsResult.CriticalPoint criticalPoint = new EtopsResult.CriticalPoint(
                critical.coordinates().lat().setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP),
                critical.coordinates().lon().setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP),
                scale(critical.elapsedMin(), TIME_SCALE),
                critical.nearest().icao(),
                scale(critical.distanceNm(), DISTANCE_SCALE),
                scale(diversionTimeMin(critical.distanceNm(), diversionSpeed), TIME_SCALE));

        List<EtopsResult.Alternate> alternates = suitable.stream()
                .sorted(Comparator
                        .comparing((Airport airport) -> minDistanceByAirport.get(airport.icao()))
                        .thenComparing(Airport::icao))
                .limit(ETOPS_ALTERNATE_LIMIT)
                .map(airport -> new EtopsResult.Alternate(
                        airport.icao(),
                        airport.name(),
                        scale(minDistanceByAirport.get(airport.icao()), DISTANCE_SCALE),
                        longestRunway(airport).lengthM(),
                        Boolean.TRUE.equals(context.weatherOk().get(airport.icao()))))
                .toList();

        return new EtopsResult(
                true,
                rule,
                diversionSpeed,
                scale(radiusRaw, DISTANCE_SCALE),
                scale(maxNearestDistance, DISTANCE_SCALE),
                scale(maxTime, TIME_SCALE),
                withinLimit,
                suitable.size(),
                criticalPoint,
                alternates);
    }

    private Coordinates interpolate(Coordinates from, Coordinates to, BigDecimal fraction) {
        if (fraction.signum() <= 0) {
            return from;
        }
        if (fraction.compareTo(BigDecimal.ONE) >= 0) {
            return to;
        }
        double lat1 = Math.toRadians(from.lat().doubleValue());
        double lon1 = Math.toRadians(from.lon().doubleValue());
        double lat2 = Math.toRadians(to.lat().doubleValue());
        double lon2 = Math.toRadians(to.lon().doubleValue());
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLon / 2), 2);
        double delta = 2 * Math.asin(Math.sqrt(Math.min(1.0d, a)));
        if (delta < 1e-12d) {
            return from;
        }
        double f = fraction.doubleValue();
        double sinDelta = Math.sin(delta);
        double weightFrom = Math.sin((1 - f) * delta) / sinDelta;
        double weightTo = Math.sin(f * delta) / sinDelta;
        double x = weightFrom * Math.cos(lat1) * Math.cos(lon1)
                + weightTo * Math.cos(lat2) * Math.cos(lon2);
        double y = weightFrom * Math.cos(lat1) * Math.sin(lon1)
                + weightTo * Math.cos(lat2) * Math.sin(lon2);
        double z = weightFrom * Math.sin(lat1) + weightTo * Math.sin(lat2);
        double lat = Math.atan2(z, Math.sqrt(x * x + y * y));
        double lon = Math.atan2(y, x);
        return new Coordinates(
                BigDecimal.valueOf(Math.toDegrees(lat)).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP),
                BigDecimal.valueOf(Math.toDegrees(lon)).setScale(INTERMEDIATE_SCALE, RoundingMode.HALF_UP));
    }

    private static BigDecimal diversionTimeMin(BigDecimal distanceNm, BigDecimal speedKt) {
        return distanceNm.divide(speedKt, 12, RoundingMode.HALF_UP)
                .multiply(SIXTY)
                .setScale(TIME_SCALE, RoundingMode.HALF_UP);
    }

    private static long minutesToSeconds(BigDecimal minutes) {
        return minutes.multiply(SIXTY).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    static Runway longestRunway(Airport airport) {
        return airport.runways().stream()
                .sorted(Comparator.comparingInt(Runway::lengthM).reversed()
                        .thenComparing(Runway::designator))
                .findFirst()
                .orElse(new Runway("", 0));
    }

    private static void addWarningOnce(List<Warning> warnings, Warning warning) {
        if (warnings.stream().noneMatch(existing -> existing.code().equals(warning.code()))) {
            warnings.add(warning);
        }
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value);
    }

    private static BigDecimal scale(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP);
    }

    private static long roundKg(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static double normalizeDegrees(double degrees) {
        double normalized = degrees % 360.0d;
        return normalized < 0 ? normalized + 360.0d : normalized;
    }

    private record PlannedEdge(String from, String to, String airway, BigDecimal distanceNm) {
    }

    private record SegmentPerformance(Wind wind, BigDecimal groundSpeedKt, BigDecimal timeMinRaw, BigDecimal fuelRawKg) {
    }

    private record ScoredAlternate(Airport airport, BigDecimal distanceRaw, boolean weatherOk, BigDecimal score) {
    }

    private record AlternateSelection(ScoredAlternate selected, List<AlternateResult> topThree) {
    }

    private record EtopsSample(Coordinates coordinates, BigDecimal elapsedMin, Airport nearest, BigDecimal distanceNm) {
    }
}
