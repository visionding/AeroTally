package com.aerotally.aeroinfo.web;

import com.aerotally.aeroinfo.generated.api.AeroInfoInternalApi;
import com.aerotally.aeroinfo.generated.model.AeroBriefing;
import com.aerotally.aeroinfo.generated.model.AeroBriefingRequest;
import com.aerotally.aeroinfo.generated.model.AeroBriefingResult;
import com.aerotally.aeroinfo.generated.model.BriefingPoint;
import com.aerotally.aeroinfo.generated.model.WindProfile;
import com.aerotally.aeroinfo.notam.NotamProvider;
import com.aerotally.aeroinfo.weather.MockWeatherProvider;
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

    public AeroInfoInternalController(WeatherProvider weatherProvider, NotamProvider notamProvider) {
        this.weatherProvider = weatherProvider;
        this.notamProvider = notamProvider;
    }

    @Override
    public ResponseEntity<AeroBriefingResult> getAeroBriefing(AeroBriefingRequest request) {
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
        for (String station : stationSet) {
            WeatherObservation metar = weatherProvider.metar(station, etd);
            WeatherObservation taf = weatherProvider.taf(station, etd);
            stationWeather.add(WeatherController.toSnapshot(metar));
            stationWeather.add(WeatherController.toSnapshot(taf));
        }

        List<com.aerotally.aeroinfo.generated.model.Notam> notams = notamProvider
                .forStations(stationSet, etd, eta)
                .stream()
                .map(NotamController::toNotam)
                .toList();

        AeroBriefing briefing = new AeroBriefing();
        briefing.setGeneratedAt(OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        briefing.setSource(MockWeatherProvider.SOURCE);
        briefing.setStale(false);
        briefing.setWinds(winds);
        briefing.setStationWeather(stationWeather);
        briefing.setNotams(notams);

        AeroBriefingResult body = new AeroBriefingResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(briefing);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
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
