package com.aerotally.aeroinfo.notam;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Deterministic demo NOTAM provider: one sample notice per requested station. Not operational data.
 */
@Component
public class MockNotamProvider implements NotamProvider {

    public static final String SOURCE = "MOCK";

    @Override
    public List<NotamRecord> forStations(Collection<String> stations, Instant from, Instant to) {
        if (stations == null || stations.isEmpty()) {
            return List.of();
        }
        Instant validFrom = from == null ? Instant.now().truncatedTo(ChronoUnit.HOURS) : from;
        Instant validTo = to == null ? validFrom.plus(24, ChronoUnit.HOURS) : to;
        List<NotamRecord> notams = new ArrayList<>();
        for (String station : stations) {
            String icao = station.toUpperCase();
            notams.add(new NotamRecord(
                    "DEMO-" + icao + "-001",
                    icao,
                    icao.charAt(0) + "FIR",
                    "AIRPORT",
                    validFrom,
                    validTo,
                    "DEMO NOTAM: " + icao + " SAMPLE ADVISORY, NOT FOR OPERATIONAL USE.",
                    SOURCE,
                    false));
        }
        return notams;
    }

    @Override
    public String source() {
        return SOURCE;
    }
}
