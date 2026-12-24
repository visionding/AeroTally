package com.aerotally.aeroinfo.weather;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * Deterministic demo weather provider. Same station/point, hour and altitude always produce
 * the same observation. Never represents real weather.
 */
@Component
public class MockWeatherProvider implements WeatherProvider {

    public static final String SOURCE = "MOCK";
    private static final DateTimeFormatter METAR_TIME = DateTimeFormatter.ofPattern("ddHHmm'Z'")
            .withZone(ZoneOffset.UTC);

    @Override
    public WeatherObservation metar(String stationIcao, Instant at) {
        Instant effective = effectiveHour(at);
        int hash = fnv1a(stationIcao + ":" + effective.getEpochSecond() + ":METAR");
        int windDir = hash % 36 * 10;
        int windKt = 5 + (hash >>> 8) % 25;
        int temp = -5 + (hash >>> 4) % 35;
        int dew = temp - 3 - (hash >>> 12) % 5;
        String raw = String.format("METAR %s %s %03d%02dKT CAVOK %02d/%02d Q1018 (DEMO)",
                stationIcao, METAR_TIME.format(effective), windDir, windKt, temp, dew);
        return new WeatherObservation(stationIcao, "METAR", raw, effective, effective, effective.plus(1, ChronoUnit.HOURS),
                SOURCE, false);
    }

    @Override
    public WeatherObservation taf(String stationIcao, Instant at) {
        Instant effective = effectiveHour(at);
        int hash = fnv1a(stationIcao + ":" + effective.getEpochSecond() + ":TAF");
        int windDir = hash % 36 * 10;
        int windKt = 5 + (hash >>> 8) % 20;
        String raw = String.format("TAF %s %s %03d%02dKT CAVOK TEMPO 1200/1500 4000 SHRA (DEMO)",
                stationIcao, METAR_TIME.format(effective), windDir, windKt);
        return new WeatherObservation(stationIcao, "TAF", raw, effective, effective,
                effective.plus(24, ChronoUnit.HOURS), SOURCE, false);
    }

    @Override
    public WindObservation wind(String ident, int altitudeFt, Instant at) {
        Instant effective = effectiveHour(at);
        int hash = fnv1a(ident.toUpperCase() + ":" + altitudeFt + ":" + effective.getEpochSecond() + ":WIND");
        int windDir = hash % 36 * 10;
        int windKt = 10 + (hash >>> 8) % 50;
        double isa = 15.0d - 1.98d * (altitudeFt / 1000.0d);
        double variation = ((hash >>> 4) % 7) - 3;
        BigDecimal tempC = BigDecimal.valueOf(isa + variation).setScale(1, RoundingMode.HALF_UP);
        return new WindObservation(ident.toUpperCase(), altitudeFt, windDir, windKt, tempC);
    }

    @Override
    public String source() {
        return SOURCE;
    }

    private static Instant effectiveHour(Instant at) {
        Instant base = at == null ? Instant.now() : at;
        return base.truncatedTo(ChronoUnit.HOURS);
    }

    static int fnv1a(String value) {
        int hash = 0x811c9dc5;
        for (int i = 0; i < value.length(); i++) {
            hash ^= value.charAt(i);
            hash *= 0x01000193;
        }
        return hash & 0x7fffffff;
    }
}
