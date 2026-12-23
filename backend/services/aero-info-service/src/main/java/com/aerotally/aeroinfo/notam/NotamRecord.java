package com.aerotally.aeroinfo.notam;

import java.time.Instant;

public record NotamRecord(
        String id,
        String airportIcao,
        String fir,
        String classification,
        Instant validFrom,
        Instant validTo,
        String text,
        String source,
        boolean stale) {
}
