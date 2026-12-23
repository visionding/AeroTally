package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record LegResult(
        int seq,
        String from,
        String to,
        String airway,
        BigDecimal distanceNm,
        BigDecimal trueCourseDeg,
        int windDirDeg,
        int windKt,
        BigDecimal groundSpeedKt,
        BigDecimal timeMin,
        long fuelKg,
        int altitudeFt) {
}
