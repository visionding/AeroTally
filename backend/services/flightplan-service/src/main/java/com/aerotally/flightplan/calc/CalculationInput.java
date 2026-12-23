package com.aerotally.flightplan.calc;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * User-supplied planning inputs. Units: NM / kg / ft / kt / min / UTC.
 */
public record CalculationInput(
        String origin,
        String destination,
        String aircraftType,
        String fuelPolicyId,
        Instant etdUtc,
        long payloadKg,
        BigDecimal costIndex,
        int cruiseAltitudeFt,
        RouteMode routeMode,
        String routeText,
        String alternateIcao,
        BigDecimal alternateRadiusNm,
        long extraFuelKg) {
}
