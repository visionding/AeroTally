package com.aerotally.aeroinfo.weather;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic demo SIGMET provider: one sample advisory per requested FIR and hour.
 * Never represents real SIGMET data.
 */
@Component
public class MockSigmetProvider implements SigmetProvider {

    public static final String SOURCE = "MOCK";
    private static final List<String> DEFAULT_FIRS = List.of("ZSHA", "ZBPE", "ZGZU");
    private static final String[] PHENOMENA = {"TURB", "TS", "ICE"};

    @Override
    public List<SigmetRecord> active(String fir, Instant at) {
        Instant base = (at == null ? Instant.now() : at).truncatedTo(ChronoUnit.HOURS);
        Instant validFrom = base.minus(1, ChronoUnit.HOURS);
        Instant validTo = base.plus(6, ChronoUnit.HOURS);
        List<String> firs = fir == null || fir.isBlank()
                ? DEFAULT_FIRS
                : List.of(fir.toUpperCase(Locale.ROOT));
        List<SigmetRecord> sigmets = new ArrayList<>();
        for (String item : firs) {
            String phenomenon = phenomenonFor(item);
            sigmets.add(new SigmetRecord(
                    "DEMO-" + item + "-SIGMET-1",
                    item,
                    phenomenon,
                    validFrom,
                    validTo,
                    textFor(item, phenomenon),
                    SOURCE,
                    false));
        }
        return sigmets;
    }

    @Override
    public String source() {
        return SOURCE;
    }

    static String phenomenonFor(String fir) {
        return switch (fir) {
            case "ZSHA" -> "TURB";
            case "ZBPE" -> "TS";
            case "ZGZU" -> "ICE";
            default -> PHENOMENA[Math.floorMod(fir.hashCode(), PHENOMENA.length)];
        };
    }

    private static String textFor(String fir, String phenomenon) {
        return switch (phenomenon) {
            case "TS" -> "DEMO SIGMET " + fir + " 1: EMBD TS FCST WITH GRADUAL INTENSIFICATION. "
                    + "NOT FOR OPERATIONAL USE.";
            case "ICE" -> "DEMO SIGMET " + fir + " 1: MOD ICE FCST BETWEEN FL100 AND FL200. "
                    + "NOT FOR OPERATIONAL USE.";
            default -> "DEMO SIGMET " + fir + " 1: MOD TURB FCST BETWEEN FL280 AND FL380. "
                    + "NOT FOR OPERATIONAL USE.";
        };
    }
}
