package com.aerotally.flightplan.calc;

import java.math.BigDecimal;
import java.util.List;

/**
 * Demo-grade ETOPS assessment. Still-air diversion speed is 0.85 x effective TAS; suitable
 * airports are those whose longest runway meets the aircraft requirement. Not for dispatch.
 */
public record EtopsResult(
        boolean enabled,
        int ruleTimeMin,
        BigDecimal diversionSpeedKt,
        BigDecimal radiusNm,
        BigDecimal maxDiversionDistanceNm,
        BigDecimal maxDiversionTimeMin,
        boolean withinLimit,
        int suitableAirportCount,
        CriticalPoint criticalPoint,
        List<Alternate> alternates) {

    public EtopsResult {
        alternates = List.copyOf(alternates);
    }

    public record CriticalPoint(
            BigDecimal lat,
            BigDecimal lon,
            BigDecimal elapsedMin,
            String nearestIcao,
            BigDecimal nearestDistanceNm,
            BigDecimal nearestTimeMin) {
    }

    public record Alternate(
            String icao,
            String name,
            BigDecimal distanceToRouteNm,
            int runwayLengthM,
            boolean weatherOk) {
    }
}
