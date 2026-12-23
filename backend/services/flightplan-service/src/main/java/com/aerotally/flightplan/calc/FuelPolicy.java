package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record FuelPolicy(
        String id,
        BigDecimal contingencyPct,
        int finalReserveMin,
        BigDecimal holdingFlowKgH,
        BigDecimal taxiKg,
        int taxiMin) {
}
