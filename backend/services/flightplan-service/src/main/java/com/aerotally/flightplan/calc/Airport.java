package com.aerotally.flightplan.calc;

import java.util.List;

public record Airport(String icao, String name, Coordinates coordinates, List<Runway> runways) {

    public Airport {
        if (icao == null || coordinates == null) {
            throw new IllegalArgumentException("icao and coordinates are required");
        }
        runways = runways == null ? List.of() : List.copyOf(runways);
    }
}
