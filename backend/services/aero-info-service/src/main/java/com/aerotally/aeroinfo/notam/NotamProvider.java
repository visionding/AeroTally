package com.aerotally.aeroinfo.notam;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Anti-corruption seam for NOTAM data.
 */
public interface NotamProvider {

    List<NotamRecord> forStations(Collection<String> stations, Instant from, Instant to);

    /**
     * Stable source label for records returned by this provider.
     */
    String source();
}
