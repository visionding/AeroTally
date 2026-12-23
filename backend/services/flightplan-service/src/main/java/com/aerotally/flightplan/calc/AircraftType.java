package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record AircraftType(
        String id,
        BigDecimal tasKt,
        BigDecimal fuelFlowKgH,
        long mtowKg,
        long mlwKg,
        long mzfwKg,
        long dowKg,
        long maxFuelKg,
        int runwayLenM) {
}
