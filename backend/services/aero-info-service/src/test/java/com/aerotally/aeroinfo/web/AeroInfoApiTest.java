package com.aerotally.aeroinfo.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
class AeroInfoApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearSyncRuns() {
        jdbc.update("DELETE FROM sync_run");
    }

    @Test
    void unauthenticatedWeatherRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/weather/metar/ZSPD"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void metarAndTafAreServedFromMockProvider() throws Exception {
        mockMvc.perform(get("/api/v1/weather/metar/ZSPD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.stationIcao").value("ZSPD"))
                .andExpect(jsonPath("$.data.kind").value("METAR"))
                .andExpect(jsonPath("$.data.raw", containsString("(DEMO)")))
                .andExpect(jsonPath("$.data.source").value("MOCK"))
                .andExpect(jsonPath("$.data.stale").value(false));

        mockMvc.perform(get("/api/v1/weather/taf/ZSPD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("TAF"))
                .andExpect(jsonPath("$.data.raw", containsString("TAF ZSPD")));
    }

    @Test
    void sigmetsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/weather/sigmets"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void sigmetsAreServedFromMockProviderAndFilteredByFir() throws Exception {
        mockMvc.perform(get("/api/v1/weather/sigmets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[*].source", hasItem("MOCK")))
                .andExpect(jsonPath("$.data.items[0].stale").value(false))
                .andExpect(jsonPath("$.data.items[0].text", containsString("DEMO SIGMET")))
                .andExpect(jsonPath("$.data.items[0].text", containsString("NOT FOR OPERATIONAL USE")));

        mockMvc.perform(get("/api/v1/weather/sigmets")
                        .param("fir", "ZSHA")
                        .param("validAt", "2027-01-01T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value("DEMO-ZSHA-SIGMET-1"))
                .andExpect(jsonPath("$.data.items[0].fir").value("ZSHA"))
                .andExpect(jsonPath("$.data.items[0].phenomenon").value("TURB"))
                .andExpect(jsonPath("$.data.items[0].validFrom").value("2026-12-31T23:00:00Z"))
                .andExpect(jsonPath("$.data.items[0].validTo").value("2027-01-01T06:00:00Z"));

        mockMvc.perform(get("/api/v1/weather/sigmets").param("fir", "zsha"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/weather/sigmets").param("fir", "ZSH"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void notamsCanBeFilteredAndPaged() throws Exception {
        mockMvc.perform(get("/api/v1/notams").param("airport", "ZSPD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].airportIcao").value("ZSPD"));

        mockMvc.perform(get("/api/v1/notams").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(5))
                .andExpect(jsonPath("$.data.items", hasSize(2)));
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void internalBriefingReturnsWindsStationWeatherAndNotams() throws Exception {
        String body = """
                {
                  "stations": ["ZSPD", "ZBAA"],
                  "points": [
                    {"ident": "ZSPD", "lat": 31.1443, "lon": 121.8083},
                    {"ident": "PUD", "lat": 31.60, "lon": 121.30},
                    {"ident": "ZBAA", "lat": 40.0799, "lon": 116.6031}
                  ],
                  "altitudeFt": 33000,
                  "etdUtc": "2026-12-22T08:00:00Z",
                  "etaUtc": "2026-12-22T10:00:00Z"
                }
                """;
        mockMvc.perform(post("/internal/v1/aero-briefing")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("MOCK"))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.winds", hasSize(3)))
                .andExpect(jsonPath("$.data.winds[*].ident", hasItem("PUD")))
                .andExpect(jsonPath("$.data.winds[*].altitudeFt", hasItem(33000)))
                .andExpect(jsonPath("$.data.winds[0].windDirDeg").isNumber())
                .andExpect(jsonPath("$.data.winds[0].windKt").isNumber())
                .andExpect(jsonPath("$.data.stationWeather", hasSize(4)))
                .andExpect(jsonPath("$.data.stationWeather[*].kind", hasItem("METAR")))
                .andExpect(jsonPath("$.data.stationWeather[*].kind", hasItem("TAF")))
                .andExpect(jsonPath("$.data.notams", hasSize(2)))
                .andExpect(jsonPath("$.data.notams[*].airportIcao", hasItem("ZSPD")));
    }

    @Test
    void opsSyncRunsRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/internal/v1/ops/sync-runs"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void opsSyncRunsRecordsProviderPulls() throws Exception {
        mockMvc.perform(get("/api/v1/weather/metar/ZSPD"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/notams").param("airport", "ZSPD"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/internal/v1/ops/sync-runs").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].id").value(org.hamcrest.Matchers.startsWith("sr_")))
                .andExpect(jsonPath("$.data.items[0].dataset").value("NOTAM"))
                .andExpect(jsonPath("$.data.items[0].provider").value("MOCK"))
                .andExpect(jsonPath("$.data.items[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].fetched").value(1))
                .andExpect(jsonPath("$.data.items[0].upserted").value(0))
                .andExpect(jsonPath("$.data.items[0].failed").value(0))
                .andExpect(jsonPath("$.data.items[1].dataset").value("WEATHER"))
                .andExpect(jsonPath("$.data.items[1].lastSuccessAt").exists())
                .andExpect(jsonPath("$.data.generatedAt").exists());

        Integer persisted = jdbc.queryForObject("SELECT COUNT(*) FROM sync_run", Integer.class);
        org.assertj.core.api.Assertions.assertThat(persisted).isEqualTo(2);
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void syncRunsAreReadFromDatabaseAndHonorLimit() throws Exception {
        mockMvc.perform(get("/api/v1/weather/taf/ZSPD")).andExpect(status().isOk());
        jdbc.update("""
                INSERT INTO sync_run (public_id, provider, dataset, started_at, finished_at, duration_ms,
                                      status, fetched, upserted, failed, error_code)
                VALUES ('sr_999', 'FAA_NOTAM', 'NOTAM', TIMESTAMP WITH TIME ZONE '2099-01-01 00:00:00+00',
                        TIMESTAMP WITH TIME ZONE '2099-01-01 00:00:01+00', 12, 'FAILED', 0, 0, 1, 'upstream timeout')
                """);

        mockMvc.perform(get("/internal/v1/ops/sync-runs").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value("sr_999"))
                .andExpect(jsonPath("$.data.items[0].provider").value("FAA_NOTAM"))
                .andExpect(jsonPath("$.data.items[0].status").value("FAILED"));
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void invalidBriefingAltitudeIsRejected() throws Exception {
        String body = """
                {"stations": ["ZSPD"], "altitudeFt": 1000}
                """;
        mockMvc.perform(post("/internal/v1/aero-briefing")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }
}
