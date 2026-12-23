package com.aerotally.flightplan.calc;

import java.math.BigDecimal;

public record AirwaySegment(String fromIdent, String toIdent, BigDecimal distanceNm) {

    public AirwaySegment {
        if (fromIdent == null || toIdent == null || distanceNm == null) {
            throw new IllegalArgumentException("fromIdent, toIdent and distanceNm are required");
        }
    }
}
