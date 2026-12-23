package com.aerotally.flightplan.calc;

public record Runway(String designator, int lengthM) {

    public Runway {
        if (designator == null) {
            throw new IllegalArgumentException("designator is required");
        }
    }
}
