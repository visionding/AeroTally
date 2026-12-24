package com.aerotally.aeroinfo.weather;

import java.time.Instant;

/**
 * Anti-corruption seam for weather data. Providers return normalized observations only.
 */
public interface WeatherProvider {

    WeatherObservation metar(String stationIcao, Instant at);

    WeatherObservation taf(String stationIcao, Instant at);

    WindObservation wind(String ident, int altitudeFt, Instant at);

    /**
     * Stable source label for observations returned by this provider.
     */
    String source();
}
