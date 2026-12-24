package com.aerotally.aeroinfo.web;

import com.aerotally.aeroinfo.generated.model.AeroBriefingRequest;
import com.aerotally.aeroinfo.generated.model.AeroBriefingResult;
import com.aerotally.aeroinfo.generated.model.BriefingPoint;
import com.aerotally.aeroinfo.notam.NotamProvider;
import com.aerotally.aeroinfo.notam.NotamRecord;
import com.aerotally.aeroinfo.ops.SyncRunTracker;
import com.aerotally.aeroinfo.weather.WeatherObservation;
import com.aerotally.aeroinfo.weather.WeatherProvider;
import com.aerotally.aeroinfo.weather.WindObservation;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AeroInfoInternalControllerTest {

    @Test
    void briefingPropagatesProviderSourcesAndStaleFlags() {
        Instant now = Instant.parse("2026-12-24T04:00:00Z");
        WeatherProvider weather = new WeatherProvider() {
            @Override
            public WeatherObservation metar(String stationIcao, Instant at) {
                return new WeatherObservation(stationIcao, "METAR", "RAW METAR", now, now, now.plusSeconds(3600),
                        "NOAA_AWC", false);
            }

            @Override
            public WeatherObservation taf(String stationIcao, Instant at) {
                return new WeatherObservation(stationIcao, "TAF", "RAW TAF", now, now, now.plusSeconds(86400),
                        "MOCK_FALLBACK", true);
            }

            @Override
            public WindObservation wind(String ident, int altitudeFt, Instant at) {
                return new WindObservation(ident, altitudeFt, 270, 20, BigDecimal.valueOf(-40));
            }

            @Override
            public String source() {
                return "NOAA_AWC";
            }
        };
        NotamProvider notams = new NotamProvider() {
            @Override
            public List<NotamRecord> forStations(Collection<String> stations, Instant from, Instant to) {
                Instant validTo = to == null ? from.plusSeconds(3600) : to;
                return List.of(new NotamRecord("FAA-1", "ZSPD", "ZSHA", "DOMESTIC", from, validTo,
                        "REAL NOTAM", "FAA_NOTAM", false));
            }

            @Override
            public String source() {
                return "FAA_NOTAM";
            }
        };
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:aero_info_controller_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS sync_run");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration-h2/V1__sync_run.sql"))
                .execute(dataSource);
        SyncRunTracker tracker = new SyncRunTracker(jdbc);
        AeroInfoInternalController controller = new AeroInfoInternalController(weather, notams, tracker);
        AeroBriefingRequest request = new AeroBriefingRequest();
        request.setStations(List.of("ZSPD"));
        BriefingPoint point = new BriefingPoint();
        point.setIdent("PUD");
        request.setPoints(List.of(point));
        request.setAltitudeFt(33000);

        AeroBriefingResult result = controller.getAeroBriefing(request).getBody();

        assertThat(result).isNotNull();
        assertThat(result.getData().getSource()).isEqualTo("NOAA_AWC+FAA_NOTAM");
        assertThat(result.getData().getStale()).isTrue();
        assertThat(result.getData().getStationWeather()).hasSize(2);
        assertThat(result.getData().getNotams()).hasSize(1);
        assertThat(result.getData().getNotams().get(0).getSource()).isEqualTo("FAA_NOTAM");
        assertThat(tracker.recent(10)).hasSize(2);
        assertThat(tracker.recent(10).get(0).getDataset()).isEqualTo(com.aerotally.aeroinfo.generated.model.OpsSyncRun.DatasetEnum.NOTAM);
    }
}
