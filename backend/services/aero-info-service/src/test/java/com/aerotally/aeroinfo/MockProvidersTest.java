package com.aerotally.aeroinfo;

import com.aerotally.aeroinfo.notam.MockNotamProvider;
import com.aerotally.aeroinfo.notam.NotamRecord;
import com.aerotally.aeroinfo.weather.MockSigmetProvider;
import com.aerotally.aeroinfo.weather.MockWeatherProvider;
import com.aerotally.aeroinfo.weather.SigmetRecord;
import com.aerotally.aeroinfo.weather.WeatherObservation;
import com.aerotally.aeroinfo.weather.WindObservation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MockProvidersTest {

    private final MockWeatherProvider weather = new MockWeatherProvider();
    private final MockNotamProvider notams = new MockNotamProvider();
    private final MockSigmetProvider sigmets = new MockSigmetProvider();
    private static final Instant AT = Instant.parse("2026-12-22T08:00:00Z");

    @Test
    void weatherIsDeterministicForStationHourAndAltitude() {
        WeatherObservation first = weather.metar("ZSPD", AT);
        WeatherObservation second = weather.metar("ZSPD", AT.plusSeconds(120));

        assertThat(first.raw()).isEqualTo(second.raw()).contains("METAR ZSPD").contains("(DEMO)");
        assertThat(first.source()).isEqualTo("MOCK");
        assertThat(first.stale()).isFalse();
        assertThat(first.kind()).isEqualTo("METAR");
        assertThat(first.issuedAt()).isEqualTo(AT);
        assertThat(first.validTo()).isEqualTo(AT.plusSeconds(3600));

        WeatherObservation taf = weather.taf("ZSPD", AT);
        assertThat(taf.kind()).isEqualTo("TAF");
        assertThat(taf.raw()).startsWith("TAF ZSPD").contains("(DEMO)");
        assertThat(taf.validTo()).isEqualTo(AT.plusSeconds(24 * 3600));

        WindObservation wind1 = weather.wind("pud", 33000, AT);
        WindObservation wind2 = weather.wind("PUD", 33000, AT);
        assertThat(wind1).isEqualTo(wind2);
        assertThat(wind1.ident()).isEqualTo("PUD");
        assertThat(wind1.windDirDeg()).isBetween(0, 359);
        assertThat(wind1.windKt()).isBetween(10, 59);
        assertThat(wind1.tempC()).isNotNull();
    }

    @Test
    void notamsReturnOneDeterministicNoticePerStation() {
        List<NotamRecord> result = notams.forStations(List.of("ZSPD", "ZBAA"), AT, AT.plusSeconds(3600));

        assertThat(result).hasSize(2);
        assertThat(result.get(0).id()).isEqualTo("DEMO-ZSPD-001");
        assertThat(result.get(0).airportIcao()).isEqualTo("ZSPD");
        assertThat(result.get(0).text()).contains("DEMO NOTAM").contains("ZSPD");
        assertThat(result.get(0).source()).isEqualTo("MOCK");
        assertThat(result.get(0).stale()).isFalse();
        assertThat(result.get(0).validFrom()).isEqualTo(AT);
        assertThat(result.get(0).validTo()).isEqualTo(AT.plusSeconds(3600));
        assertThat(result.get(1).airportIcao()).isEqualTo("ZBAA");
    }

    @Test
    void notamsForEmptyStationsIsEmpty() {
        assertThat(notams.forStations(List.of(), AT, AT.plusSeconds(3600))).isEmpty();
    }

    @Test
    void sigmetsAreDeterministicPerFirAndHour() {
        List<SigmetRecord> all = sigmets.active(null, AT);
        List<SigmetRecord> again = sigmets.active(null, AT.plusSeconds(120));

        assertThat(all).hasSize(3);
        assertThat(again).isEqualTo(all);
        assertThat(all.get(0).id()).isEqualTo("DEMO-ZSHA-SIGMET-1");
        assertThat(all.get(0).phenomenon()).isEqualTo("TURB");
        assertThat(all.get(0).validFrom()).isEqualTo(AT.minusSeconds(3600));
        assertThat(all.get(0).validTo()).isEqualTo(AT.plusSeconds(6 * 3600));
        assertThat(all.get(0).text()).contains("DEMO SIGMET ZSHA").contains("NOT FOR OPERATIONAL USE");
        assertThat(all.get(0).source()).isEqualTo("MOCK");
        assertThat(all.get(0).stale()).isFalse();

        List<SigmetRecord> single = sigmets.active("zsha", AT);
        assertThat(single).hasSize(1);
        assertThat(single.get(0).fir()).isEqualTo("ZSHA");
        assertThat(single.get(0).phenomenon()).isEqualTo("TURB");
    }
}
