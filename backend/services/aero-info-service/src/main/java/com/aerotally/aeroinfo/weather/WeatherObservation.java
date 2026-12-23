package com.aerotally.aeroinfo.weather;

import java.time.Instant;

public record WeatherObservation(
        String stationIcao,
        String kind,
        String raw,
        Instant issuedAt,
        Instant validFrom,
        Instant validTo,
        String source,
        boolean stale) {
}
