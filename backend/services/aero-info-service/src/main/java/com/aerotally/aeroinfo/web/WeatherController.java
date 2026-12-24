package com.aerotally.aeroinfo.web;

import com.aerotally.aeroinfo.generated.api.WeatherApi;
import com.aerotally.aeroinfo.generated.model.WeatherSnapshot;
import com.aerotally.aeroinfo.generated.model.WeatherSnapshotResult;
import com.aerotally.aeroinfo.ops.SyncRunTracker;
import com.aerotally.aeroinfo.weather.WeatherObservation;
import com.aerotally.aeroinfo.weather.WeatherProvider;
import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.trace.TraceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@RestController
public class WeatherController implements WeatherApi {

    private final WeatherProvider weatherProvider;
    private final SyncRunTracker syncRunTracker;

    public WeatherController(WeatherProvider weatherProvider, SyncRunTracker syncRunTracker) {
        this.weatherProvider = weatherProvider;
        this.syncRunTracker = syncRunTracker;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<WeatherSnapshotResult> getMetar(String icao) {
        validateIcao(icao);
        WeatherObservation observation = syncRunTracker.track("WEATHER", weatherProvider.source(),
                () -> weatherProvider.metar(icao, Instant.now()), item -> 1);
        return wrap(toSnapshot(observation));
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<WeatherSnapshotResult> getTaf(String icao) {
        validateIcao(icao);
        WeatherObservation observation = syncRunTracker.track("WEATHER", weatherProvider.source(),
                () -> weatherProvider.taf(icao, Instant.now()), item -> 1);
        return wrap(toSnapshot(observation));
    }

    static void validateIcao(String icao) {
        if (icao == null || !icao.matches("^[A-Z]{4}$")) {
            throw ApiException.validation("icao", "机场必须为 4 位大写 ICAO 代码");
        }
    }

    private static ResponseEntity<WeatherSnapshotResult> wrap(WeatherSnapshot snapshot) {
        WeatherSnapshotResult body = new WeatherSnapshotResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(snapshot);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    static WeatherSnapshot toSnapshot(WeatherObservation observation) {
        WeatherSnapshot snapshot = new WeatherSnapshot();
        snapshot.setStationIcao(observation.stationIcao());
        snapshot.setKind(WeatherSnapshot.KindEnum.fromValue(observation.kind()));
        snapshot.setRaw(observation.raw());
        snapshot.setIssuedAt(utc(observation.issuedAt()));
        snapshot.setValidFrom(utc(observation.validFrom()));
        snapshot.setValidTo(utc(observation.validTo()));
        snapshot.setSource(observation.source());
        snapshot.setStale(observation.stale());
        return snapshot;
    }

    static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
