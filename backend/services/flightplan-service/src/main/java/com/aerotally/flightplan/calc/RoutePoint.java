package com.aerotally.flightplan.calc;

public record RoutePoint(String ident, Coordinates coordinates) {

    public RoutePoint {
        if (ident == null || coordinates == null) {
            throw new IllegalArgumentException("ident and coordinates are required");
        }
    }
}
