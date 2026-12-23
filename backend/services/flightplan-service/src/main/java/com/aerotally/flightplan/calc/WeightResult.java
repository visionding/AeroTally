package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record WeightResult(
        long dowKg,
        long zfwKg,
        long towKg,
        long lwKg,
        long mtowKg,
        long mlwKg,
        long mzfwKg,
        long maxFuelKg,
        BigDecimal cgPct,
        String cgStatus,
        boolean limitsOk,
        String limitingFactor,
        long maxPayloadKg,
        String takeoffRunway,
        String landingRunway,
        int takeoffRunwayLengthM,
        int landingRunwayLengthM,
        int requiredRunwayLengthM) {

    public static final String CG_NOT_COMPUTED = "NOT_COMPUTED";
}
