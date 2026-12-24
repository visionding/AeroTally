package com.aerotally.aeroinfo.web;

import com.aerotally.aeroinfo.generated.api.AeroInfoInternalApi;
import com.aerotally.aeroinfo.generated.model.AeroBriefing;
import com.aerotally.aeroinfo.generated.model.AeroBriefingRequest;
import com.aerotally.aeroinfo.generated.model.AeroBriefingResult;
import com.aerotally.aeroinfo.generated.model.BriefingPoint;
import com.aerotally.aeroinfo.generated.model.OpsSyncRuns;
import com.aerotally.aeroinfo.generated.model.OpsSyncRunsResult;
import com.aerotally.aeroinfo.generated.model.WindProfile;
import com.aerotally.aeroinfo.notam.NotamProvider;
import com.aerotally.aeroinfo.notam.NotamRecord;
import com.aerotally.aeroinfo.ops.SyncRunTracker;
import com.aerotally.aeroinfo.weather.WeatherObservation;
import com.aerotally.aeroinfo.weather.WindObservation;
import com.aerotally.aeroinfo.weather.WeatherProvider;
import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@RestController
public class AeroInfoInternalController implements AeroInfoInternalApi {

    private final WeatherProvider weatherProvider;
    private final NotamProvider notamProvider;
    private final SyncRunTracker syncRunTracker;

    public AeroInfoInternalController(WeatherProvider weatherProvider, NotamProvider notamProvider,
                                      SyncRunTracker syncRunTracker) {
        this.weatherProvider = weatherProvider;
        this.notamProvider = notamProvider;
        this.syncRunTracker = syncRunTracker;
    }

    @Override
    public ResponseEntity<AeroBriefingResult> getAeroBriefing(AeroBriefingRequest request) {
        Instant startedAt = Instant.now();
        long startedNanos = System.nanoTime();
        try {
            if (request == null || request.getAltitudeFt() == null) {
                throw ApiException.validation("altitudeFt", "巡航高度不能为空");
            }
            int altitudeFt = request.getAltitudeFt();
            if (altitudeFt < 5000 || altitudeFt > 45000) {
                throw ApiException.validation("altitudeFt", "巡航高度必须在 5,000..45,000 ft 之间");
            }

            Instant now = Instant.now();
            Instant etd = request.getEtdUtc() == null ? now : request.getEtdUtc().toInstant();
            Instant eta = request.getEtaUtc() == null ? null : request.getEtaUtc().toInstant();

            List<WindProfile> winds = new ArrayList<>();
            if (request.getPoints() != null) {
                for (BriefingPoint point : request.getPoints()) {
                    if (point == null || point.getIdent() == null || point.getIdent().isBlank()) {
                        throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                                List.of(new FieldIssue("points", "航路点 ident 不能为空")));
                    }
                    winds.add(toWind(weatherProvider.wind(point.getIdent(), altitudeFt, etd)));
                }
            }

            Set<String> stationSet = new LinkedHashSet<>();
            if (request.getStations() != null) {
                for (String station : request.getStations()) {
                    if (station == null || !station.matches("^[A-Z]{4}$")) {
                        throw new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                                List.of(new FieldIssue("stations", "站点必须为 4 位大写 ICAO 代码")));
                    }
                    stationSet.add(station);
                }
            }

            List<com.aerotally.aeroinfo.generated.model.WeatherSnapshot> stationWeather = new ArrayList<>();
            boolean stale = false;
            for (String station : stationSet) {
                WeatherObservation metar = weatherProvider.metar(station, etd);
                WeatherObservation taf = weatherProvider.taf(station, etd);
                stale |= metar.stale() || taf.stale();
                stationWeather.add(WeatherController.toSnapshot(metar));
                stationWeather.add(WeatherController.toSnapshot(taf));
            }

            List<NotamRecord> notamRecords = notamProvider.forStations(stationSet, etd, eta);
            stale |= notamRecords.stream().anyMatch(NotamRecord::stale);
            List<com.aerotally.aeroinfo.generated.model.Notam> notams = notamRecords.stream()
                    .map(NotamController::toNotam)
                    .toList();

            AeroBriefing briefing = new AeroBriefing();
            briefing.setGeneratedAt(OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
            briefing.setSource(combineSources(weatherProvider.source(), notamProvider.source()));
            briefing.setStale(stale);
            briefing.setWinds(winds);
            briefing.setStationWeather(stationWeather);
            briefing.setNotams(notams);

            AeroBriefingResult body = new AeroBriefingResult();
            body.setCode("OK");
            body.setMessage("success");
            body.setData(briefing);
            body.setTraceId(TraceContext.currentTraceId());
            long elapsedMs = Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
            syncRunTracker.recordSuccess("WEATHER", weatherProvider.source(), startedAt, elapsedMs,
                    stationWeather.size() + winds.size());
            syncRunTracker.recordSuccess("NOTAM", notamProvider.source(), startedAt, elapsedMs, notams.size());
            return ResponseEntity.ok(body);
        } catch (RuntimeException ex) {
            if (!(ex instanceof ApiException)) {
                long elapsedMs = Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
                syncRunTracker.recordFailure("WEATHER", weatherProvider.source(), startedAt, elapsedMs, 1, ex);
                syncRunTracker.recordFailure("NOTAM", notamProvider.source(), startedAt, elapsedMs, 1, ex);
            }
            throw ex;
        }
    }

    @Override
    public ResponseEntity<OpsSyncRunsResult> getOpsSyncRuns(Integer limit) {
        int effectiveLimit = limit == null ? 20 : Math.max(1, Math.min(50, limit));
        OpsSyncRuns data = new OpsSyncRuns();
        data.setItems(syncRunTracker.recent(effectiveLimit));
        data.setGeneratedAt(OffsetDateTime.now(ZoneOffset.UTC));
        OpsSyncRunsResult body = new OpsSyncRunsResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(data);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    private static String combineSources(String weatherSource, String notamSource) {
        Set<String> sources = new LinkedHashSet<>();
        if (weatherSource != null && !weatherSource.isBlank()) {
            sources.add(weatherSource);
        }
        if (notamSource != null && !notamSource.isBlank()) {
            sources.add(notamSource);
        }
        return sources.isEmpty() ? "UNKNOWN" : String.join("+", sources);
    }

    private static WindProfile toWind(WindObservation observation) {
        WindProfile profile = new WindProfile();
        profile.setIdent(observation.ident());
        profile.setAltitudeFt(observation.altitudeFt());
        profile.setWindDirDeg(observation.windDirDeg());
        profile.setWindKt(observation.windKt());
        profile.setTempC(observation.tempC());
        return profile;
    }
}
