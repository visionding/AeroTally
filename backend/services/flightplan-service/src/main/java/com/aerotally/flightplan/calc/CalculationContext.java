package com.aerotally.flightplan.calc;

import java.util.Map;

/**
 * Reference data and dynamic inputs resolved for one calculation. Pure data, no I/O.
 *
 * @param airports all known airports (including origin/destination); used for alternate selection
 * @param routePoints known waypoints/airports referenced by the route text
 * @param airways known airways referenced by the route text, keyed by designator
 * @param winds wind at route points keyed by ident; missing entries are treated as calm
 * @param weatherOk destination/alternate weather usable flag keyed by airport ICAO
 */
public record CalculationContext(
        Airport origin,
        Airport destination,
        Map<String, Airport> airports,
        Map<String, RoutePoint> routePoints,
        Map<String, Airway> airways,
        AircraftType aircraftType,
        FuelPolicy fuelPolicy,
        Map<String, Wind> winds,
        Map<String, Boolean> weatherOk,
        boolean weatherStale,
        boolean notamUnavailable) {

    public CalculationContext {
        airports = airports == null ? Map.of() : Map.copyOf(airports);
        routePoints = routePoints == null ? Map.of() : Map.copyOf(routePoints);
        airways = airways == null ? Map.of() : Map.copyOf(airways);
        winds = winds == null ? Map.of() : Map.copyOf(winds);
        weatherOk = weatherOk == null ? Map.of() : Map.copyOf(weatherOk);
    }
}
