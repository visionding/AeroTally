package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record CalculationSummary(
        BigDecimal distanceNm,
        int flightTimeMin,
        int blockTimeMin,
        long takeoffFuelKg,
        long tripFuelKg,
        long landingFuelKg) {
}
