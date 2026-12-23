package com.aerotally.flightplan.calc;

import java.util.List;

public record CalculationResult(
        CalculationSummary summary,
        FuelBreakdown fuel,
        WeightResult weight,
        List<LegResult> legs,
        List<AlternateResult> alternates,
        List<Warning> warnings) {

    public CalculationResult {
        legs = List.copyOf(legs);
        alternates = List.copyOf(alternates);
        warnings = List.copyOf(warnings);
    }
}
