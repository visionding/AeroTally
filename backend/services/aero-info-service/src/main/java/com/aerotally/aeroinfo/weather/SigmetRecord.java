package com.aerotally.aeroinfo.weather;

import java.time.Instant;

/**
 * Normalized SIGMET advisory. Demo/mock records must not be used as operational data.
 */
public record SigmetRecord(
        String id,
        String fir,
        String phenomenon,
        Instant validFrom,
        Instant validTo,
        String text,
        String source,
        boolean stale) {
}
