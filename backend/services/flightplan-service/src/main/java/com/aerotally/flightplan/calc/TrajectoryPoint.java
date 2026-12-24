package com.aerotally.flightplan.calc;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Demo-grade 4D trajectory point. Time is derived from ETD plus cumulative segment flight time;
 * altitude is a simplified profile (0 ft at origin/destination, cruise altitude enroute).
 */
public record TrajectoryPoint(
        int seq,
        String ident,
        BigDecimal lat,
        BigDecimal lon,
        Instant timeUtc,
        BigDecimal elapsedMin,
        int altitudeFt,
        Phase phase) {

    public enum Phase {
        ORIGIN,
        ENROUTE,
        DESTINATION
    }
}
