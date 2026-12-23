package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

/**
 * WGS-84 decimal degrees (latitude, longitude).
 */
public record Coordinates(BigDecimal lat, BigDecimal lon) {

    public Coordinates {
        if (lat == null || lon == null) {
            throw new IllegalArgumentException("lat/lon are required");
        }
    }
}
