package com.aerotally.flightplan.calc;

import java.util.List;

public record CalculationResult(
        CalculationSummary summary,
        FuelBreakdown fuel,
        WeightResult weight,
        List<LegResult> legs,
        List<TrajectoryPoint> trajectory,
        EtopsResult etops,
        List<AlternateResult> alternates,
        List<Warning> warnings) {

    public CalculationResult {
        legs = List.copyOf(legs);
        trajectory = List.copyOf(trajectory);
        alternates = List.copyOf(alternates);
        warnings = List.copyOf(warnings);
    }
}
