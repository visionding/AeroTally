package com.aerotally.flightplan.calc;

import java.util.List;

public record Airway(String designator, List<AirwaySegment> segments) {

    public Airway {
        if (designator == null) {
            throw new IllegalArgumentException("designator is required");
        }
        segments = segments == null ? List.of() : List.copyOf(segments);
    }
}
