package com.aerotally.aeroinfo.weather;

import java.time.Instant;
import java.util.List;

/**
 * Anti-corruption seam for SIGMET advisories. Providers return normalized active records only.
 */
public interface SigmetProvider {

    /**
     * Active SIGMET records for the requested FIR, or for the default FIR set when {@code fir} is null.
     */
    List<SigmetRecord> active(String fir, Instant at);

    /**
     * Stable source label for records returned by this provider.
     */
    String source();
}
