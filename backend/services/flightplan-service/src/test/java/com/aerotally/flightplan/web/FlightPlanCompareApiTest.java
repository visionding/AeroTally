package com.aerotally.flightplan.web;

import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.client.QuotaClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "aerotally.outbox.scheduling-enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class FlightPlanCompareApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private NavdataClient navdataClient;

    @MockBean
    private AeroInfoClient aeroInfoClient;

    @MockBean
    private QuotaClient quotaClient;

    @BeforeEach
    void cleanPlans() {
        jdbcTemplate.update("DELETE FROM flight_plan_idempotency");
        jdbcTemplate.update("DELETE FROM flight_plan_snapshot");
        jdbcTemplate.update("DELETE FROM flight_plan");
        jdbcTemplate.execute("ALTER TABLE flight_plan ALTER COLUMN id RESTART WITH 1");
        jdbcTemplate.execute("ALTER TABLE flight_plan_snapshot ALTER COLUMN id RESTART WITH 1");
    }

    private static RequestPostProcessor tenantJwt(long tenantId, String... permissions) {
        List<String> perms = List.of(permissions);
        return jwt().jwt(j -> j.subject("2")
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "north")
                        .claim("roles", List.of("DISPATCHER"))
                        .claim("permissions", perms)
                        .claim("isPlatformAdmin", false))
                .authorities(perms.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private String inputJson(String origin, String destination, String registration, String etd) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "origin", origin,
                "destination", destination,
                "etdUtc", etd,
                "routeMode", "AIRWAY",
                "aircraftType", "A320",
                "registration", registration,
                "payloadKg", 12000,
                "costIndex", 30,
                "cruiseAltitudeFt", 33000,
                "fuelPolicyId", "standard-jet"
        )).replace("\\u0000", "");
    }

    private long insertPlan(String publicId, long tenantId, String status, int currentVersion) throws Exception {
        OffsetDateTime now = OffsetDateTime.parse("2026-12-20T00:00:00Z");
        String input = inputJson("ZSPD", "ZBAA", "B-1001", "2026-12-20T02:00:00Z");
        jdbcTemplate.update("""
                INSERT INTO flight_plan
                    (public_id, tenant_id, plan_no, origin_icao, destination_icao, aircraft_type, registration,
                     etd_utc, input_json, status, current_version, created_by, created_at, updated_at, deleted)
                VALUES (?, ?, ?, 'ZSPD', 'ZBAA', 'A320', 'B-1001', ?, ?, ?, ?, 2, ?, ?, FALSE)
                """, publicId, tenantId, "FP-CMP-" + publicId, now.plusHours(2), input, status, currentVersion, now, now);
        Long id = jdbcTemplate.queryForObject("SELECT id FROM flight_plan WHERE public_id = ?", Long.class, publicId);
        return id == null ? -1 : id;
    }

    private void insertSnapshot(long planId, long tenantId, int version, String cycle, OffsetDateTime calculatedAt,
                                Map<String, Object> result) throws Exception {
        String input = inputJson("ZSPD", "ZBAA", "B-1001", "2026-12-20T02:00:00Z");
        jdbcTemplate.update("""
                INSERT INTO flight_plan_snapshot
                    (plan_id, tenant_id, version, trigger_action, triggered_by, navdata_cycle,
                     weather_snapshot_at, input_json, result_json, calculated_at)
                VALUES (?, ?, ?, ?, 2, ?, ?, ?, ?, ?)
                """, planId, tenantId, version, version == 1 ? "CREATE" : "RECALCULATE", cycle,
                calculatedAt, input, objectMapper.writeValueAsString(result), calculatedAt);
    }

    private static Map<String, Object> leg(int seq, String from, String to, String airway, double distanceNm,
                                           double timeMin, double fuelKg, int altitudeFt) {
        Map<String, Object> leg = new LinkedHashMap<>();
        leg.put("seq", seq);
        leg.put("from", from);
        leg.put("to", to);
        leg.put("airway", airway);
        leg.put("distanceNm", distanceNm);
        leg.put("trueCourseDeg", 120.5);
        leg.put("windDirDeg", 270.0);
        leg.put("windKt", 20.0);
        leg.put("groundSpeedKt", 450.0);
        leg.put("timeMin", timeMin);
        leg.put("fuelKg", fuelKg);
        leg.put("altitudeFt", altitudeFt);
        return leg;
    }

    private static Map<String, Object> alternate(int rank, String icao, String name, double distanceNm,
                                                 boolean weatherOk, double score, String reason) {
        Map<String, Object> alt = new LinkedHashMap<>();
        alt.put("rank", rank);
        alt.put("icao", icao);
        alt.put("name", name);
        alt.put("distanceNm", distanceNm);
        alt.put("weatherOk", weatherOk);
        alt.put("score", score);
        alt.put("reason", reason);
        return alt;
    }

    private static Map<String, Object> result(double distanceNm, double flightMin, double tripFuelKg,
                                              boolean limitsOk, String limitingFactor,
                                              List<Map<String, Object>> legs, List<Map<String, Object>> alternates) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("distanceNm", distanceNm);
        summary.put("flightTimeMin", flightMin);
        summary.put("blockTimeMin", flightMin + 20);
        summary.put("takeoffFuelKg", tripFuelKg + 5000);
        summary.put("tripFuelKg", tripFuelKg);
        summary.put("landingFuelKg", 3000);

        Map<String, Object> fuel = new LinkedHashMap<>();
        fuel.put("taxiKg", 200);
        fuel.put("tripKg", tripFuelKg);
        fuel.put("contingencyKg", tripFuelKg * 0.05);
        fuel.put("alternateKg", 1200);
        fuel.put("finalReserveKg", 1500);
        fuel.put("extraKg", 0);
        fuel.put("tankeringKg", 0);
        fuel.put("takeoffFuelKg", tripFuelKg + 5000);
        fuel.put("landingFuelKg", 3000);

        Map<String, Object> weight = new LinkedHashMap<>();
        weight.put("dowKg", 42000);
        weight.put("zfwKg", 54000);
        weight.put("towKg", 69000);
        weight.put("lwKg", 66000);
        weight.put("mtowKg", 70000);
        weight.put("mlwKg", 66000);
        weight.put("mzfwKg", 58000);
        weight.put("maxFuelKg", 19000);
        weight.put("cgPct", 27.5);
        weight.put("cgStatus", "OK");
        weight.put("limitsOk", limitsOk);
        weight.put("limitingFactor", limitingFactor);
        weight.put("maxPayloadKg", 16000);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("calculatedAt", "2026-12-20T01:00:00Z");
        meta.put("navdataCycle", "2612");
        meta.put("weatherSnapshotAt", "2026-12-20T00:50:00Z");
        meta.put("stale", false);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("fuel", fuel);
        result.put("weight", weight);
        result.put("legs", legs);
        result.put("alternates", alternates);
        result.put("weather", Map.of());
        result.put("warnings", List.of());
        result.put("meta", meta);
        return result;
    }

    private void seedCompareFixture() throws Exception {
        long planId = insertPlan("fp_1", 1, "CALCULATED", 2);
        OffsetDateTime t1 = OffsetDateTime.parse("2026-12-20T01:00:00Z");
        OffsetDateTime t2 = OffsetDateTime.parse("2026-12-21T01:00:00Z");
        insertSnapshot(planId, 1, 1, "2611", t1, result(
                300, 60, 4000, true, "MTOW",
                List.of(leg(1, "ZSPD", "PUD", "A593", 120, 20, 1500, 33000),
                        leg(2, "PUD", "ZBAA", "A593", 180, 40, 2500, 33000)),
                List.of(alternate(1, "ZBTJ", "天津滨海", 120, true, 90, "天气良好"),
                        alternate(2, "ZBHH", "呼和浩特", 260, true, 80, "备选"))));
        insertSnapshot(planId, 1, 2, "2612", t2, result(
                320, 66, 4300, false, "ZFW",
                List.of(leg(1, "ZSPD", "PUD", "A593", 130, 22, 1600, 33000),
                        leg(2, "PUD", "ZBAA", "A593", 180, 40, 2500, 33000),
                        leg(3, "ZBAA", "ZBAD", "A461", 10, 4, 200, 15000)),
                List.of(alternate(1, "ZBTJ", "天津滨海", 120, false, 75, "雷暴"),
                        alternate(2, "ZBAD", "北京大兴", 30, true, 88, "新增备降"))));

        long otherId = insertPlan("fp_2", 1, "CALCULATED", 1);
        insertSnapshot(otherId, 1, 1, "2612", t2, result(
                300, 60, 4000, true, "MTOW",
                List.of(leg(1, "ZSPD", "PUD", "A593", 120, 20, 1500, 33000)),
                List.of(alternate(1, "ZBTJ", "天津滨海", 120, true, 90, "天气良好"))));

        long draftId = insertPlan("fp_3", 1, "DRAFT", 0);
        insertSnapshot(draftId, 1, 1, "2612", t2, result(
                100, 20, 1000, true, "MTOW", List.of(), List.of()));
    }

    @Test
    void comparesVersionsWithSummaryLegsFuelWeightAndAlternateDiffs() throws Exception {
        seedCompareFixture();
        String body = """
                {"left":{"planId":"fp_1","version":1},"right":{"planId":"fp_1","version":2}}
                """;
        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(1, "flightplan:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.left.planId").value("fp_1"))
                .andExpect(jsonPath("$.data.left.version").value(1))
                .andExpect(jsonPath("$.data.left.navdataCycle").value("2611"))
                .andExpect(jsonPath("$.data.right.version").value(2))
                .andExpect(jsonPath("$.data.right.registration").value("B-1001"))
                .andExpect(jsonPath("$.data.summary[?(@.key == 'distanceNm')].delta", hasItem(20.0)))
                .andExpect(jsonPath("$.data.summary[?(@.key == 'flightTimeMin')].delta", hasItem(6.0)))
                .andExpect(jsonPath("$.data.fuel[?(@.key == 'tripKg')].delta", hasItem(300.0)))
                .andExpect(jsonPath("$.data.weight.leftLimitsOk").value(true))
                .andExpect(jsonPath("$.data.weight.rightLimitsOk").value(false))
                .andExpect(jsonPath("$.data.weight.leftLimitingFactor").value("MTOW"))
                .andExpect(jsonPath("$.data.weight.rightLimitingFactor").value("ZFW"))
                .andExpect(jsonPath("$.data.weight.items[?(@.key == 'towKg')].delta", hasItem(0.0)))
                .andExpect(jsonPath("$.data.legs", hasSize(3)))
                .andExpect(jsonPath("$.data.legs[0].status").value("CHANGED"))
                .andExpect(jsonPath("$.data.legs[0].changedFields", hasItem("distanceNm")))
                .andExpect(jsonPath("$.data.legs[0].changedFields", hasItem("timeMin")))
                .andExpect(jsonPath("$.data.legs[0].changedFields", hasItem("fuelKg")))
                .andExpect(jsonPath("$.data.legs[1].status").value("UNCHANGED"))
                .andExpect(jsonPath("$.data.legs[1].changedFields", hasSize(0)))
                .andExpect(jsonPath("$.data.legs[2].status").value("ADDED"))
                .andExpect(jsonPath("$.data.legs[2].right.from").value("ZBAA"))
                .andExpect(jsonPath("$.data.alternates", hasSize(3)))
                .andExpect(jsonPath("$.data.alternates[?(@.icao == 'ZBTJ')].status", hasItem("CHANGED")))
                .andExpect(jsonPath("$.data.alternates[?(@.icao == 'ZBTJ')].changedFields", hasItem(hasItem("weatherOk"))))
                .andExpect(jsonPath("$.data.alternates[?(@.icao == 'ZBHH')].status", hasItem("REMOVED")))
                .andExpect(jsonPath("$.data.alternates[?(@.icao == 'ZBAD')].status", hasItem("ADDED")));
    }

    @Test
    void omittedVersionUsesCurrentVersionAndComparesAcrossPlans() throws Exception {
        seedCompareFixture();
        String body = """
                {"left":{"planId":"fp_1"},"right":{"planId":"fp_2"}}
                """;
        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(1, "flightplan:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.left.version").value(2))
                .andExpect(jsonPath("$.data.right.version").value(1))
                .andExpect(jsonPath("$.data.legs[1].status").value("REMOVED"))
                .andExpect(jsonPath("$.data.legs[1].left.to").value("ZBAA"));
    }

    @Test
    void rejectsDraftUncalculatedMissingVersionAndForeignTenant() throws Exception {
        seedCompareFixture();
        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(1, "flightplan:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"left":{"planId":"fp_3"},"right":{"planId":"fp_1"}}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(1, "flightplan:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"left":{"planId":"fp_1","version":9},"right":{"planId":"fp_2"}}
                                """))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(2, "flightplan:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"left":{"planId":"fp_1"},"right":{"planId":"fp_2"}}
                                """))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(1, "fleet:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"left":{"planId":"fp_1"},"right":{"planId":"fp_2"}}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/flight-plans/compare")
                        .with(tenantJwt(1, "flightplan:read"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"left":{"planId":"bad"},"right":{"planId":"fp_1"}}
                                """))
                .andExpect(status().isBadRequest());
    }
}
