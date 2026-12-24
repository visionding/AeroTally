package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.flightplan.calc.Airport;
import com.aerotally.flightplan.calc.CalculationContext;
import com.aerotally.flightplan.calc.CalculationInput;
import com.aerotally.flightplan.calc.CalculationResult;
import com.aerotally.flightplan.calc.CalculationValidationException;
import com.aerotally.flightplan.calc.FlightPlanCalculator;
import com.aerotally.flightplan.calc.RouteMode;
import com.aerotally.flightplan.calc.Wind;
import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.domain.entity.AircraftRegistrationEntity;
import com.aerotally.flightplan.domain.mapper.AircraftRegistrationMapper;
import com.aerotally.flightplan.generated.model.AlternateResult;
import com.aerotally.flightplan.generated.model.CalculationMeta;
import com.aerotally.flightplan.generated.model.CalculationResultView;
import com.aerotally.flightplan.generated.model.CalculationSummary;
import com.aerotally.flightplan.generated.model.EtopsAlternate;
import com.aerotally.flightplan.generated.model.EtopsCriticalPoint;
import com.aerotally.flightplan.generated.model.EtopsResult;
import com.aerotally.flightplan.generated.model.FlightPlanInput;
import com.aerotally.flightplan.generated.model.FuelBreakdown;
import com.aerotally.flightplan.generated.model.LegResult;
import com.aerotally.flightplan.generated.model.Notam;
import com.aerotally.flightplan.generated.model.StationWeather;
import com.aerotally.flightplan.generated.model.TrajectoryPoint;
import com.aerotally.flightplan.generated.model.Warning;
import com.aerotally.flightplan.generated.model.WeatherBriefing;
import com.aerotally.flightplan.generated.model.WeightResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class CalculationService {

    private final NavdataClient navdataClient;
    private final AeroInfoClient aeroInfoClient;
    private final AircraftRegistrationMapper registrationMapper;
    private final FlightPlanCalculator calculator = new FlightPlanCalculator();
    private final Semaphore bulkhead;
    private final long bulkheadWaitMs;
    private final long singleFlightTimeoutMs;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, CompletableFuture<PreparedCalculation>> inFlight =
            new ConcurrentHashMap<>();

    public CalculationService(NavdataClient navdataClient,
                              AeroInfoClient aeroInfoClient,
                              AircraftRegistrationMapper registrationMapper,
                              ObjectMapper objectMapper,
                              @Value("${aerotally.calculation.bulkhead-permits:0}") int bulkheadPermits,
                              @Value("${aerotally.calculation.bulkhead-wait-ms:0}") long bulkheadWaitMs,
                              @Value("${aerotally.calculation.single-flight-timeout-ms:8000}")
                              long singleFlightTimeoutMs) {
        this.navdataClient = navdataClient;
        this.aeroInfoClient = aeroInfoClient;
        this.registrationMapper = registrationMapper;
        this.objectMapper = objectMapper;
        int permits = bulkheadPermits > 0
                ? bulkheadPermits : Math.max(2, Runtime.getRuntime().availableProcessors() * 2);
        this.bulkhead = new Semaphore(permits, true);
        this.bulkheadWaitMs = Math.max(0L, bulkheadWaitMs);
        this.singleFlightTimeoutMs = Math.max(1L, singleFlightTimeoutMs);
    }

    public record PreparedCalculation(FlightPlanInput input, CalculationResultView result) {
    }

    public FlightPlanInput normalizeAndValidateBasicInput(FlightPlanInput input) {
        if (input == null) {
            throw validation("input", "计算输入不能为空");
        }
        String origin = requirePattern(input.getOrigin(), "^[A-Z]{4}$", "origin", "起飞机场必须为 4 位 ICAO 代码");
        String destination = requirePattern(input.getDestination(), "^[A-Z]{4}$", "destination", "降落机场必须为 4 位 ICAO 代码");
        if (origin.equals(destination)) {
            throw validation("destination", "起降机场不能相同");
        }
        if (input.getEtdUtc() == null) {
            throw validation("etdUtc", "预计起飞时间不能为空");
        }
        Instant etd = input.getEtdUtc().toInstant();
        Instant now = Instant.now();
        if (etd.isBefore(now.minus(Duration.ofHours(24))) || etd.isAfter(now.plus(Duration.ofDays(10)))) {
            throw validation("etdUtc", "ETD 必须在 now-24h ~ now+10d 范围内");
        }
        if (input.getRouteMode() == null) {
            throw validation("routeMode", "航路模式不能为空");
        }
        String routeText = input.getRouteText();
        if (routeText != null && routeText.length() > 1000) {
            throw validation("routeText", "航路文本不能超过 1000 字符");
        }
        if (input.getRouteMode() == FlightPlanInput.RouteModeEnum.AIRWAY
                && (routeText == null || routeText.isBlank())) {
            throw validation("routeText", "AIRWAY 模式必须填写航路");
        }
        String aircraftType = requirePattern(input.getAircraftType(), "^[A-Z0-9]{2,8}$", "aircraftType", "机型代码无效");
        if (input.getFuelPolicyId() == null || input.getFuelPolicyId().isBlank()) {
            throw validation("fuelPolicyId", "燃油政策不能为空");
        }
        if (input.getPayloadKg() == null || input.getPayloadKg() < 0 || input.getPayloadKg() > 1_000_000L) {
            throw validation("payloadKg", "业载必须在 0..1,000,000 kg 之间");
        }
        if (input.getCostIndex() == null || input.getCostIndex() < 0 || input.getCostIndex() > 999) {
            throw validation("costIndex", "成本指数必须在 0..999 之间");
        }
        if (input.getCruiseAltitudeFt() == null || input.getCruiseAltitudeFt() < 5000
                || input.getCruiseAltitudeFt() > 45000 || input.getCruiseAltitudeFt() % 1000 != 0) {
            throw validation("cruiseAltitudeFt", "巡航高度必须在 5,000..45,000 ft 之间且步长为 1,000");
        }
        long extraFuel = input.getExtraFuelKg() == null ? 0L : input.getExtraFuelKg();
        if (extraFuel < 0 || extraFuel > 100_000L) {
            throw validation("extraFuelKg", "额外油量必须在 0..100,000 kg 之间");
        }
        if (input.getAlternateRadiusNm() != null
                && (input.getAlternateRadiusNm() < 50 || input.getAlternateRadiusNm() > 500)) {
            throw validation("alternateRadiusNm", "备降半径必须在 50..500 NM 之间");
        }
        int etopsMinutes = input.getEtopsMinutes() == null ? 0 : input.getEtopsMinutes();
        if (etopsMinutes != 0 && (etopsMinutes < 60 || etopsMinutes > 370)) {
            throw validation("etopsMinutes", "ETOPS 改航时间须为 0（关闭）或 60–370 分钟");
        }
        String alternateIcao = input.getAlternateIcao();
        if (alternateIcao != null && !alternateIcao.isBlank()) {
            alternateIcao = alternateIcao.trim().toUpperCase(Locale.ROOT);
            if (!alternateIcao.matches("^[A-Z]{4}$")) {
                throw validation("alternateIcao", "备降机场必须为 4 位 ICAO 代码");
            }
            if (alternateIcao.equals(origin) || alternateIcao.equals(destination)) {
                throw validation("alternateIcao", "备降机场不能是起降机场");
            }
        } else {
            alternateIcao = null;
        }
        String registration = input.getRegistration();
        registration = registration == null || registration.isBlank()
                ? null : registration.trim().toUpperCase(Locale.ROOT);

        return new FlightPlanInput()
                .origin(origin)
                .destination(destination)
                .etdUtc(input.getEtdUtc().withOffsetSameInstant(ZoneOffset.UTC))
                .routeMode(input.getRouteMode())
                .routeText(routeText == null ? null : routeText.trim())
                .aircraftType(aircraftType)
                .registration(registration)
                .payloadKg(input.getPayloadKg())
                .costIndex(input.getCostIndex())
                .cruiseAltitudeFt(input.getCruiseAltitudeFt())
                .fuelPolicyId(input.getFuelPolicyId().trim())
                .extraFuelKg(extraFuel)
                .alternateIcao(alternateIcao)
                .alternateRadiusNm(input.getAlternateRadiusNm())
                .etopsMinutes(etopsMinutes);
    }

    public FlightPlanInput normalizeAndValidateDraftInput(FlightPlanInput rawInput, long tenantId) {
        FlightPlanInput input = normalizeAndValidateBasicInput(rawInput);
        validateRegistration(input, tenantId);
        return input;
    }

    public PreparedCalculation prepare(FlightPlanInput rawInput, long tenantId) {
        FlightPlanInput input = normalizeAndValidateBasicInput(rawInput);
        validateRegistration(input, tenantId);
        String key = singleFlightKey(input, tenantId);
        CompletableFuture<PreparedCalculation> mine = new CompletableFuture<>();
        CompletableFuture<PreparedCalculation> existing = inFlight.putIfAbsent(key, mine);
        if (existing != null) {
            return copyOf(awaitInFlight(key, existing));
        }
        try {
            boolean acquired;
            try {
                acquired = bulkheadWaitMs <= 0
                        ? bulkhead.tryAcquire()
                        : bulkhead.tryAcquire(bulkheadWaitMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                acquired = false;
            }
            if (!acquired) {
                throw new ApiException(ErrorCode.CALC_BUSY, "计算服务繁忙，请稍后重试");
            }
            try {
                PreparedCalculation prepared = prepareNormalized(input);
                mine.complete(prepared);
                return prepared;
            } finally {
                bulkhead.release();
            }
        } catch (RuntimeException ex) {
            mine.completeExceptionally(ex);
            throw ex;
        } catch (Error ex) {
            mine.completeExceptionally(ex);
            throw ex;
        } finally {
            inFlight.remove(key, mine);
        }
    }

    private PreparedCalculation prepareNormalized(FlightPlanInput input) {
        RouteMode mode = input.getRouteMode() == FlightPlanInput.RouteModeEnum.GREAT_CIRCLE
                ? RouteMode.GREAT_CIRCLE : RouteMode.AIRWAY;
        List<String> routeTokens = mode == RouteMode.AIRWAY
                ? splitRouteTokens(input.getRouteText())
                : List.of();

        NavdataClient.NavdataContext nav = navdataClient.fetchContext(
                input.getOrigin(), input.getDestination(), input.getAircraftType(),
                input.getFuelPolicyId(), routeTokens);

        Airport origin = nav.airports().get(input.getOrigin());
        Airport destination = nav.airports().get(input.getDestination());
        if (origin == null) {
            throw validation("origin", "起飞机场不存在或未启用");
        }
        if (destination == null) {
            throw validation("destination", "降落机场不存在或未启用");
        }

        Instant now = Instant.now();
        AeroInfoClient.AeroBriefingDto briefing = fetchBriefing(nav, input);
        WeatherBriefing weather = toWeatherBriefing(briefing, now);
        Map<String, Wind> winds = toWinds(briefing);
        Map<String, Boolean> weatherOk = toWeatherOk(briefing, nav.airports().keySet());
        boolean stale = briefing == null || briefing.stale();
        boolean notamUnavailable = briefing == null || briefing.notams() == null;

        CalculationInput calcInput = new CalculationInput(
                input.getOrigin(),
                input.getDestination(),
                input.getAircraftType(),
                input.getFuelPolicyId(),
                input.getEtdUtc().toInstant(),
                input.getPayloadKg(),
                BigDecimal.valueOf(input.getCostIndex()),
                input.getCruiseAltitudeFt(),
                mode,
                input.getRouteText(),
                input.getAlternateIcao(),
                input.getAlternateRadiusNm() == null ? null : BigDecimal.valueOf(input.getAlternateRadiusNm()),
                input.getExtraFuelKg(),
                input.getEtopsMinutes() == null ? 0 : input.getEtopsMinutes());
        CalculationContext context = new CalculationContext(
                origin,
                destination,
                new LinkedHashMap<>(nav.airports()),
                new LinkedHashMap<>(nav.routePoints()),
                new LinkedHashMap<>(nav.airways()),
                nav.aircraftType(),
                nav.fuelPolicy(),
                winds,
                weatherOk,
                stale,
                notamUnavailable);

        CalculationResult result;
        try {
            result = calculator.calculate(calcInput, context);
        } catch (CalculationValidationException ex) {
            throw validation(ex.field(), ex.getMessage());
        }

        Instant calculatedAt = Instant.now();
        CalculationResultView view = toResultView(result, nav, weather, calculatedAt, stale);
        return new PreparedCalculation(input, view);
    }

    public CalculationResultView withVersion(CalculationResultView result, int version) {
        if (result == null) {
            return null;
        }
        CalculationResultView copy = objectMapper.convertValue(result, CalculationResultView.class);
        if (copy.getMeta() != null) {
            copy.getMeta().setVersion(version);
        }
        return copy;
    }

    private PreparedCalculation copyOf(PreparedCalculation source) {
        FlightPlanInput inputCopy = objectMapper.convertValue(source.input(), FlightPlanInput.class);
        CalculationResultView resultCopy = objectMapper.convertValue(source.result(), CalculationResultView.class);
        return new PreparedCalculation(inputCopy, resultCopy);
    }

    private PreparedCalculation awaitInFlight(String key, CompletableFuture<PreparedCalculation> future) {
        try {
            return future.get(singleFlightTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            if (!future.isDone()) {
                inFlight.remove(key, future);
            }
            throw new ApiException(ErrorCode.CALC_BUSY, "计算服务繁忙，请稍后重试");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.CALC_BUSY, "计算服务繁忙，请稍后重试");
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("single-flight calculation failed", cause);
        }
    }

    private static String singleFlightKey(FlightPlanInput input, long tenantId) {
        String canonical = tenantId + "|" + input.getOrigin() + "|" + input.getDestination()
                + "|" + input.getEtdUtc().toInstant() + "|" + input.getRouteMode()
                + "|" + (input.getRouteText() == null ? "" : input.getRouteText())
                + "|" + input.getAircraftType() + "|"
                + (input.getRegistration() == null ? "" : input.getRegistration())
                + "|" + input.getPayloadKg() + "|" + input.getCostIndex()
                + "|" + input.getCruiseAltitudeFt() + "|" + input.getFuelPolicyId()
                + "|" + input.getExtraFuelKg() + "|"
                + (input.getAlternateIcao() == null ? "" : input.getAlternateIcao())
                + "|" + (input.getAlternateRadiusNm() == null ? "" : input.getAlternateRadiusNm())
                + "|" + input.getEtopsMinutes();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private void validateRegistration(FlightPlanInput input, long tenantId) {
        if (input.getRegistration() == null) {
            return;
        }
        AircraftRegistrationEntity registration = registrationMapper.selectOne(
                new LambdaQueryWrapper<AircraftRegistrationEntity>()
                        .eq(AircraftRegistrationEntity::getTenantId, tenantId)
                        .eq(AircraftRegistrationEntity::getRegistration, input.getRegistration())
                        .eq(AircraftRegistrationEntity::getStatus, "ACTIVE"));
        if (registration == null) {
            throw validation("registration", "机号不存在、未启用或不属于当前租户");
        }
        if (!input.getAircraftType().equalsIgnoreCase(registration.getAircraftTypeId())) {
            throw validation("registration", "机号与所选机型不匹配");
        }
    }

    private AeroInfoClient.AeroBriefingDto fetchBriefing(NavdataClient.NavdataContext nav, FlightPlanInput input) {
        Set<String> stations = new LinkedHashSet<>(nav.airports().keySet());
        Set<String> pointIdents = new LinkedHashSet<>(nav.airports().keySet());
        pointIdents.addAll(nav.routePoints().keySet());
        List<Map<String, Object>> points = new ArrayList<>();
        for (String ident : pointIdents) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("ident", ident);
            if (nav.airports().containsKey(ident)) {
                Airport airport = nav.airports().get(ident);
                point.put("lat", airport.coordinates().lat());
                point.put("lon", airport.coordinates().lon());
            } else {
                var routePoint = nav.routePoints().get(ident);
                point.put("lat", routePoint.coordinates().lat());
                point.put("lon", routePoint.coordinates().lon());
            }
            points.add(point);
        }
        try {
            return aeroInfoClient.fetchBriefing(new ArrayList<>(stations), points,
                    input.getCruiseAltitudeFt(), input.getEtdUtc());
        } catch (RestClientException ex) {
            return null;
        }
    }

    private static WeatherBriefing toWeatherBriefing(AeroInfoClient.AeroBriefingDto briefing, Instant now) {
        WeatherBriefing weather = new WeatherBriefing();
        if (briefing == null) {
            OffsetDateTime ts = utc(now);
            weather.setGeneratedAt(ts);
            weather.setObservedAt(ts);
            weather.setSource("UNAVAILABLE");
            weather.setStale(true);
            weather.setStationWeather(List.of());
            weather.setNotams(List.of());
            return weather;
        }
        OffsetDateTime generatedAt = briefing.generatedAt() == null ? utc(now) : briefing.generatedAt();
        OffsetDateTime observedAt = generatedAt;
        List<StationWeather> stationWeather = new ArrayList<>();
        if (briefing.stationWeather() != null) {
            for (AeroInfoClient.StationWeatherDto item : briefing.stationWeather()) {
                StationWeather mapped = new StationWeather();
                mapped.setStationIcao(item.stationIcao());
                mapped.setKind(StationWeather.KindEnum.fromValue(item.kind()));
                mapped.setRaw(item.raw());
                mapped.setIssuedAt(item.issuedAt());
                mapped.setValidFrom(item.validFrom());
                mapped.setValidTo(item.validTo());
                mapped.setSource(item.source());
                mapped.setStale(item.stale());
                stationWeather.add(mapped);
                if (item.issuedAt() != null && item.issuedAt().isAfter(observedAt)) {
                    observedAt = item.issuedAt();
                }
            }
        }
        List<Notam> notams = new ArrayList<>();
        if (briefing.notams() != null) {
            for (AeroInfoClient.NotamDto item : briefing.notams()) {
                Notam mapped = new Notam();
                mapped.setId(item.id());
                mapped.setAirportIcao(item.airportIcao());
                mapped.setFir(item.fir());
                mapped.setClassification(item.classification());
                mapped.setValidFrom(item.validFrom());
                mapped.setValidTo(item.validTo());
                mapped.setText(item.text());
                mapped.setSource(item.source());
                mapped.setStale(item.stale());
                notams.add(mapped);
            }
        }
        weather.setGeneratedAt(generatedAt);
        weather.setObservedAt(observedAt);
        weather.setSource(briefing.source() == null ? "UNAVAILABLE" : briefing.source());
        weather.setStale(briefing.stale());
        weather.setStationWeather(stationWeather);
        weather.setNotams(notams);
        return weather;
    }

    private static Map<String, Wind> toWinds(AeroInfoClient.AeroBriefingDto briefing) {
        Map<String, Wind> winds = new HashMap<>();
        if (briefing == null || briefing.winds() == null) {
            return winds;
        }
        for (AeroInfoClient.WindDto wind : briefing.winds()) {
            if (wind.ident() == null) {
                continue;
            }
            int direction = Math.floorMod(wind.windDirDeg(), 360);
            int speed = Math.max(0, wind.windKt());
            winds.put(wind.ident().toUpperCase(Locale.ROOT), new Wind(direction, speed));
        }
        return winds;
    }

    private static Map<String, Boolean> toWeatherOk(AeroInfoClient.AeroBriefingDto briefing, Set<String> airportIds) {
        Map<String, Boolean> weatherOk = new HashMap<>();
        for (String airport : airportIds) {
            weatherOk.put(airport, false);
        }
        if (briefing == null || briefing.stationWeather() == null) {
            return weatherOk;
        }
        for (AeroInfoClient.StationWeatherDto item : briefing.stationWeather()) {
            if (!"METAR".equalsIgnoreCase(item.kind()) || item.stationIcao() == null) {
                continue;
            }
            boolean ok = item.raw() != null && !item.raw().isBlank()
                    && !item.raw().contains("TS") && !item.raw().contains("FG")
                    && !item.raw().contains("+RA");
            if (weatherOk.containsKey(item.stationIcao())) {
                weatherOk.put(item.stationIcao(), ok);
            }
        }
        return weatherOk;
    }

    private static CalculationResultView toResultView(CalculationResult result,
                                                     NavdataClient.NavdataContext nav,
                                                     WeatherBriefing weather,
                                                     Instant calculatedAt,
                                                     boolean stale) {
        CalculationResultView view = new CalculationResultView();
        CalculationSummary summary = new CalculationSummary();
        summary.setDistanceNm(result.summary().distanceNm());
        summary.setFlightTimeMin(result.summary().flightTimeMin());
        summary.setBlockTimeMin(result.summary().blockTimeMin());
        summary.setTakeoffFuelKg(result.summary().takeoffFuelKg());
        summary.setTripFuelKg(result.summary().tripFuelKg());
        summary.setLandingFuelKg(result.summary().landingFuelKg());
        view.setSummary(summary);

        FuelBreakdown fuel = new FuelBreakdown();
        fuel.setTaxiKg(result.fuel().taxiKg());
        fuel.setTripKg(result.fuel().tripKg());
        fuel.setContingencyKg(result.fuel().contingencyKg());
        fuel.setAlternateKg(result.fuel().alternateKg());
        fuel.setFinalReserveKg(result.fuel().finalReserveKg());
        fuel.setExtraKg(result.fuel().extraKg());
        fuel.setTankeringKg(result.fuel().tankeringKg());
        fuel.setTakeoffFuelKg(result.fuel().takeoffFuelKg());
        fuel.setLandingFuelKg(result.fuel().landingFuelKg());
        view.setFuel(fuel);

        WeightResult weight = new WeightResult();
        weight.setDowKg(result.weight().dowKg());
        weight.setZfwKg(result.weight().zfwKg());
        weight.setTowKg(result.weight().towKg());
        weight.setLwKg(result.weight().lwKg());
        weight.setMtowKg(result.weight().mtowKg());
        weight.setMlwKg(result.weight().mlwKg());
        weight.setMzfwKg(result.weight().mzfwKg());
        weight.setMaxFuelKg(result.weight().maxFuelKg());
        weight.setCgPct(result.weight().cgPct());
        weight.setCgStatus(result.weight().cgStatus());
        weight.setLimitsOk(result.weight().limitsOk());
        if (result.weight().limitingFactor() != null) {
            weight.setLimitingFactor(WeightResult.LimitingFactorEnum.fromValue(result.weight().limitingFactor()));
        }
        weight.setMaxPayloadKg(result.weight().maxPayloadKg());
        weight.setTakeoffRunway(result.weight().takeoffRunway());
        weight.setLandingRunway(result.weight().landingRunway());
        weight.setTakeoffRunwayLengthM(result.weight().takeoffRunwayLengthM());
        weight.setLandingRunwayLengthM(result.weight().landingRunwayLengthM());
        weight.setRequiredRunwayLengthM(result.weight().requiredRunwayLengthM());
        view.setWeight(weight);

        List<LegResult> legs = new ArrayList<>();
        for (var leg : result.legs()) {
            LegResult mapped = new LegResult();
            mapped.setSeq(leg.seq());
            mapped.setFrom(leg.from());
            mapped.setTo(leg.to());
            mapped.setAirway(leg.airway());
            mapped.setDistanceNm(leg.distanceNm());
            mapped.setTrueCourseDeg(leg.trueCourseDeg());
            mapped.setWindDirDeg(leg.windDirDeg());
            mapped.setWindKt(leg.windKt());
            mapped.setGroundSpeedKt(leg.groundSpeedKt());
            mapped.setTimeMin(leg.timeMin());
            mapped.setFuelKg(leg.fuelKg());
            mapped.setAltitudeFt(leg.altitudeFt());
            legs.add(mapped);
        }
        view.setLegs(legs);

        List<TrajectoryPoint> trajectory = new ArrayList<>();
        for (var point : result.trajectory()) {
            TrajectoryPoint mapped = new TrajectoryPoint();
            mapped.setSeq(point.seq());
            mapped.setIdent(point.ident());
            mapped.setLat(point.lat());
            mapped.setLon(point.lon());
            mapped.setTimeUtc(utc(point.timeUtc()));
            mapped.setElapsedMin(point.elapsedMin());
            mapped.setAltitudeFt(point.altitudeFt());
            mapped.setPhase(TrajectoryPoint.PhaseEnum.fromValue(point.phase().name()));
            trajectory.add(mapped);
        }
        view.setTrajectory(trajectory);

        var calcEtops = result.etops();
        EtopsResult etops = new EtopsResult();
        etops.setEnabled(calcEtops.enabled());
        etops.setRuleTimeMin(calcEtops.ruleTimeMin());
        etops.setDiversionSpeedKt(calcEtops.diversionSpeedKt());
        etops.setRadiusNm(calcEtops.radiusNm());
        etops.setMaxDiversionDistanceNm(calcEtops.maxDiversionDistanceNm());
        etops.setMaxDiversionTimeMin(calcEtops.maxDiversionTimeMin());
        etops.setWithinLimit(calcEtops.withinLimit());
        etops.setSuitableAirportCount(calcEtops.suitableAirportCount());
        if (calcEtops.criticalPoint() != null) {
            var calcCritical = calcEtops.criticalPoint();
            EtopsCriticalPoint critical = new EtopsCriticalPoint();
            critical.setLat(calcCritical.lat());
            critical.setLon(calcCritical.lon());
            critical.setElapsedMin(calcCritical.elapsedMin());
            critical.setNearestIcao(calcCritical.nearestIcao());
            critical.setNearestDistanceNm(calcCritical.nearestDistanceNm());
            critical.setNearestTimeMin(calcCritical.nearestTimeMin());
            etops.setCriticalPoint(critical);
        }
        List<EtopsAlternate> etopsAlternates = new ArrayList<>();
        for (var alternate : calcEtops.alternates()) {
            EtopsAlternate mapped = new EtopsAlternate();
            mapped.setIcao(alternate.icao());
            mapped.setName(alternate.name());
            mapped.setDistanceToRouteNm(alternate.distanceToRouteNm());
            mapped.setRunwayLengthM(alternate.runwayLengthM());
            mapped.setWeatherOk(alternate.weatherOk());
            etopsAlternates.add(mapped);
        }
        etops.setAlternates(etopsAlternates);
        view.setEtops(etops);

        List<AlternateResult> alternates = new ArrayList<>();
        for (var alternate : result.alternates()) {
            AlternateResult mapped = new AlternateResult();
            mapped.setRank(alternate.rank());
            mapped.setIcao(alternate.icao());
            mapped.setName(alternate.name());
            mapped.setDistanceNm(alternate.distanceNm());
            mapped.setWeatherOk(alternate.weatherOk());
            mapped.setScore(alternate.score());
            mapped.setReason(alternate.reason());
            alternates.add(mapped);
        }
        view.setAlternates(alternates);
        view.setWeather(weather);

        List<Warning> warnings = new ArrayList<>();
        for (var warning : result.warnings()) {
            warnings.add(new Warning(warning.code(), warning.message(),
                    Warning.SeverityEnum.fromValue(warning.severity().name())));
        }
        view.setWarnings(warnings);

        CalculationMeta meta = new CalculationMeta();
        meta.setCalculatedAt(utc(calculatedAt));
        meta.setNavdataCycle(nav.navdataCycle());
        meta.setWeatherSnapshotAt(weather.getGeneratedAt());
        meta.setStale(stale);
        view.setMeta(meta);
        return view;
    }

    private static List<String> splitRouteTokens(String routeText) {
        if (routeText == null || routeText.isBlank()) {
            return List.of();
        }
        String[] parts = routeText.trim().toUpperCase(Locale.ROOT).split("\\s+");
        if (parts.length > 200) {
            throw validation("routeText", "航路 token 数量不能超过 200");
        }
        return List.of(parts);
    }

    private static String requirePattern(String value, String regex, String field, String message) {
        if (value == null || !value.trim().toUpperCase(Locale.ROOT).matches(regex)) {
            throw validation(field, message);
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
