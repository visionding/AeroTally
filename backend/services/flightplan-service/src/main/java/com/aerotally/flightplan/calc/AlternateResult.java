package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record AlternateResult(
        int rank,
        String icao,
        String name,
        BigDecimal distanceNm,
        boolean weatherOk,
        BigDecimal score,
        String reason) {
}
