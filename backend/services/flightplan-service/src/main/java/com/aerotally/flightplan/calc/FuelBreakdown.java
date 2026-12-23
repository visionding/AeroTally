package com.aerotally.flightplan.calc;

public record FuelBreakdown(
        long taxiKg,
        long tripKg,
        long contingencyKg,
        long alternateKg,
        long finalReserveKg,
        long extraKg,
        long tankeringKg,
        long takeoffFuelKg,
        long landingFuelKg) {
}
