package com.aerotally.flightplan.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.messaging.InMemoryMessagePublisher;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.flightplan.calc.AircraftType;
import com.aerotally.flightplan.calc.Airport;
import com.aerotally.flightplan.calc.Airway;
import com.aerotally.flightplan.calc.AirwaySegment;
import com.aerotally.flightplan.calc.Coordinates;
import com.aerotally.flightplan.calc.FuelPolicy;
import com.aerotally.flightplan.calc.RoutePoint;
import com.aerotally.flightplan.calc.Runway;
import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.client.QuotaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "aerotally.outbox.scheduling-enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("memory")
class FlightPlanApiTest {

    private static final List<String> ALL_PERMISSIONS = List.of(
            "flightplan:read", "flightplan:create", "flightplan:update", "flightplan:delete", "flightplan:export");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryMessagePublisher messagePublisher;

    @MockBean
    private NavdataClient navdataClient;

    @MockBean
    private AeroInfoClient aeroInfoClient;

    @MockBean
    private QuotaClient quotaClient;

    @BeforeEach
    void setUp() {
        messagePublisher.clear();
        jdbcTemplate.update("DELETE FROM flight_plan_idempotency");
        jdbcTemplate.update("DELETE FROM flight_plan_snapshot");
        jdbcTemplate.update("DELETE FROM flight_plan");
        jdbcTemplate.update("DELETE FROM outbox_event");
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(navdataContext());
        when(aeroInfoClient.fetchBriefing(anyList(), anyList(), anyInt(), any()))
                .thenReturn(aeroBriefing());
        doNothing().when(quotaClient).consume(anyLong(), anyString(), anyString(), anyString());
    }

    private static RequestPostProcessor tenantJwt(long tenantId, long userId, List<String> permissions) {
        return jwt().jwt(j -> j.subject(String.valueOf(userId))
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "north")
                        .claim("roles", List.of(tenantId == 1 ? "DISPATCHER" : "VIEWER"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private static RequestPostProcessor dispatcher() {
        return tenantJwt(1L, 2L, ALL_PERMISSIONS);
    }

    private static String inputJson(String origin, String destination, String routeText, String registration) {
        String etd = Instant.now().plusSeconds(3600).toString();
        return """
                {
                  "input": {
                    "origin": "%s",
                    "destination": "%s",
                    "etdUtc": "%s",
                    "routeMode": "AIRWAY",
                    "routeText": "%s",
                    "aircraftType": "A320",
                    "registration": %s,
                    "payloadKg": 12000,
                    "costIndex": 30,
                    "cruiseAltitudeFt": 33000,
                    "fuelPolicyId": "standard-jet",
                    "extraFuelKg": 0,
                    "alternateRadiusNm": 200
                  }
                }
                """.formatted(origin, destination, etd, routeText,
                registration == null ? "null" : "\"" + registration + "\"");
    }

    private static String inputJsonWithEtops(int etopsMinutes) {
        String etd = Instant.now().plusSeconds(3600).toString();
        return """
                {
                  "input": {
                    "origin": "ZSPD",
                    "destination": "ZBAA",
                    "etdUtc": "%s",
                    "routeMode": "AIRWAY",
                    "routeText": "ZSPD A593 PUD ZBAA",
                    "aircraftType": "A320",
                    "payloadKg": 12000,
                    "costIndex": 30,
                    "cruiseAltitudeFt": 33000,
                    "fuelPolicyId": "standard-jet",
                    "extraFuelKg": 0,
                    "alternateRadiusNm": 200,
                    "etopsMinutes": %d
                  }
                }
                """.formatted(etd, etopsMinutes);
    }

    private static String createJson(boolean draft, boolean calculate, String registration) {
        String etd = Instant.now().plusSeconds(3600).toString();
        return """
                {
                  "draft": %s,
                  "calculate": %s,
                  "input": {
                    "origin": "ZSPD",
                    "destination": "ZBAA",
                    "etdUtc": "%s",
                    "routeMode": "AIRWAY",
                    "routeText": "ZSPD A593 PUD ZBAA",
                    "aircraftType": "A320",
                    "registration": %s,
                    "payloadKg": 12000,
                    "costIndex": 30,
                    "cruiseAltitudeFt": 33000,
                    "fuelPolicyId": "standard-jet",
                    "extraFuelKg": 0,
                    "alternateRadiusNm": 200
                  }
                }
                """.formatted(draft, calculate, etd,
                registration == null ? "null" : "\"" + registration + "\"");
    }

    private static NavdataClient.NavdataContext navdataContext() {
        Map<String, Airport> airports = new LinkedHashMap<>();
        airports.put("ZSPD", new Airport("ZSPD", "上海浦东国际机场",
                new Coordinates(new BigDecimal("31.1443"), new BigDecimal("121.8083")),
                List.of(new Runway("18L", 3800), new Runway("36R", 3800))));
        airports.put("ZBAA", new Airport("ZBAA", "北京首都国际机场",
                new Coordinates(new BigDecimal("40.0799"), new BigDecimal("116.6031")),
                List.of(new Runway("18L", 3800), new Runway("36R", 3800))));
        airports.put("ZBTJ", new Airport("ZBTJ", "天津滨海国际机场",
                new Coordinates(new BigDecimal("39.1249"), new BigDecimal("117.3462")),
                List.of(new Runway("16R", 3200), new Runway("34L", 3200))));
        Map<String, RoutePoint> points = new LinkedHashMap<>();
        points.put("PUD", new RoutePoint("PUD", new Coordinates(new BigDecimal("31.1400"), new BigDecimal("121.8000"))));
        Map<String, Airway> airways = new LinkedHashMap<>();
        airways.put("A593", new Airway("A593", List.of(
                new AirwaySegment("ZSPD", "PUD", new BigDecimal("36.5")),
                new AirwaySegment("PUD", "ZBAA", new BigDecimal("560.0")))));
        AircraftType aircraft = new AircraftType("A320", new BigDecimal("450"), new BigDecimal("2400"),
                78000, 66000, 62500, 42100, 24210, 1800);
        FuelPolicy policy = new FuelPolicy("standard-jet", new BigDecimal("5"), 45,
                new BigDecimal("2400"), new BigDecimal("220"), 15);
        return new NavdataClient.NavdataContext("DEMO-2614", airports, points, airways, aircraft, policy);
    }

    private static AeroInfoClient.AeroBriefingDto aeroBriefing() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<AeroInfoClient.WindDto> winds = List.of(
                new AeroInfoClient.WindDto("ZSPD", 33000, 270, 30, new BigDecimal("-50")),
                new AeroInfoClient.WindDto("PUD", 33000, 270, 35, new BigDecimal("-51")),
                new AeroInfoClient.WindDto("ZBAA", 33000, 280, 25, new BigDecimal("-52")),
                new AeroInfoClient.WindDto("ZBTJ", 33000, 280, 20, new BigDecimal("-52")));
        List<AeroInfoClient.StationWeatherDto> weather = List.of(
                new AeroInfoClient.StationWeatherDto("ZSPD", "METAR", "METAR ZSPD 230000Z 12008KT CAVOK 12/05 Q1018 (DEMO)",
                        now, now, now.plusHours(1), "MOCK", false),
                new AeroInfoClient.StationWeatherDto("ZBAA", "METAR", "METAR ZBAA 230000Z 12008KT CAVOK 12/05 Q1018 (DEMO)",
                        now, now, now.plusHours(1), "MOCK", false),
                new AeroInfoClient.StationWeatherDto("ZBTJ", "METAR", "METAR ZBTJ 230000Z 12008KT CAVOK 12/05 Q1018 (DEMO)",
                        now, now, now.plusHours(1), "MOCK", false));
        List<AeroInfoClient.NotamDto> notams = List.of(
                new AeroInfoClient.NotamDto("DEMO-ZSPD-001", "ZSPD", "ZSHA", "AIRPORT",
                        now, now.plusHours(24), "DEMO NOTAM", "MOCK", false));
        return new AeroInfoClient.AeroBriefingDto(now, "MOCK", false, winds, weather, notams);
    }

    @Test
    void unauthenticatedAndUnauthorizedRequestsAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/flight-plans"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(tenantJwt(1L, 2L, List.of("flightplan:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void previewCalculatesWithoutPersistingOrConsumingQuota() throws Exception {
        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "preview-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", "B-1001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.input.origin").value("ZSPD"))
                .andExpect(jsonPath("$.data.result.summary.distanceNm").isNumber())
                .andExpect(jsonPath("$.data.result.legs.length()").value(2))
                .andExpect(jsonPath("$.data.result.legs[0].airway").value("A593"))
                .andExpect(jsonPath("$.data.result.weight.cgStatus").value("NOT_COMPUTED"))
                .andExpect(jsonPath("$.data.result.warnings[?(@.code == 'DEMO_DATA_NOT_FOR_DISPATCH')]").exists())
                .andExpect(jsonPath("$.data.result.alternates[0].icao").value("ZBTJ"))
                .andExpect(jsonPath("$.data.result.trajectory.length()").value(3))
                .andExpect(jsonPath("$.data.result.trajectory[0].ident").value("ZSPD"))
                .andExpect(jsonPath("$.data.result.trajectory[0].phase").value("ORIGIN"))
                .andExpect(jsonPath("$.data.result.trajectory[1].ident").value("PUD"))
                .andExpect(jsonPath("$.data.result.trajectory[1].phase").value("ENROUTE"))
                .andExpect(jsonPath("$.data.result.trajectory[2].ident").value("ZBAA"))
                .andExpect(jsonPath("$.data.result.trajectory[2].phase").value("DESTINATION"))
                .andExpect(jsonPath("$.data.result.etops.enabled").value(false))
                .andExpect(jsonPath("$.data.result.etops.withinLimit").value(true))
                .andExpect(jsonPath("$.data.result.meta.navdataCycle").value("DEMO-2614"));

        verify(quotaClient, never()).consume(anyLong(), anyString(), anyString(), anyString());
        verify(quotaClient, never()).release(anyLong(), anyString(), anyString(), anyString());
        Integer plans = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(plans).isZero();
    }

    @Test
    void previewWithEtopsReturnsAssessmentAndRejectsInvalidRuleTime() throws Exception {
        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJsonWithEtops(120)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.input.etopsMinutes").value(120))
                .andExpect(jsonPath("$.data.result.etops.enabled").value(true))
                .andExpect(jsonPath("$.data.result.etops.ruleTimeMin").value(120))
                .andExpect(jsonPath("$.data.result.etops.diversionSpeedKt").isNumber())
                .andExpect(jsonPath("$.data.result.etops.radiusNm").isNumber())
                .andExpect(jsonPath("$.data.result.etops.withinLimit").value(true))
                .andExpect(jsonPath("$.data.result.etops.suitableAirportCount").value(3))
                .andExpect(jsonPath("$.data.result.etops.criticalPoint.nearestIcao").exists())
                .andExpect(jsonPath("$.data.result.etops.criticalPoint.lat").isNumber())
                .andExpect(jsonPath("$.data.result.etops.alternates.length()").value(3))
                .andExpect(jsonPath("$.data.result.etops.alternates[0].icao").exists());

        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJsonWithEtops(30)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("etopsMinutes"));
    }

    @Test
    void createCalculatedPlanConsumesQuotaAndPersistsVersionOne() throws Exception {
        mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "create-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(false, true, "B-1001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(org.hamcrest.Matchers.matchesPattern("^fp_[1-9][0-9]*$")))
                .andExpect(jsonPath("$.data.planNo").value(org.hamcrest.Matchers.startsWith("FP-")))
                .andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.result.meta.version").value(1))
                .andExpect(jsonPath("$.data.result.weather.source").value("MOCK"));

        ArgumentCaptor<String> quotaKey = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> requestHash = ArgumentCaptor.forClass(String.class);
        verify(quotaClient).consume(eq(1L), quotaKey.capture(), eq("CREATE"), requestHash.capture());
        assertThat(quotaKey.getValue()).isNotEqualTo("create-key-1");
        assertThat(quotaKey.getValue()).matches("^[0-9a-f-]{36}$");
        assertThat(requestHash.getValue()).matches("^[0-9a-f]{64}$");

        InOrder order = inOrder(quotaClient, navdataClient);
        order.verify(quotaClient).consume(eq(1L), anyString(), eq("CREATE"), anyString());
        order.verify(navdataClient).fetchContext(anyString(), anyString(), anyString(), anyString(), anyList());
        String id = firstPlanId();

        mockMvc.perform(get("/api/v1/flight-plans").with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].origin").value("ZSPD"))
                .andExpect(jsonPath("$.data.items[0].destination").value("ZBAA"));

        mockMvc.perform(get("/api/v1/flight-plans/" + id).with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.result.summary.takeoffFuelKg").isNumber());

        mockMvc.perform(get("/api/v1/flight-plans").with(dispatcher()).param("q", "ZSPD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(get("/api/v1/flight-plans").with(tenantJwt(2L, 9L, List.of("flightplan:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(get("/api/v1/flight-plans/" + id).with(tenantJwt(2L, 9L, List.of("flightplan:read"))))
                .andExpect(status().isNotFound());

        var events = messagePublisher.published("at-plan-calculated");
        assertThat(events).hasSize(1);
        String payload = String.valueOf(events.get(0).payload());
        assertThat(payload).contains("\"event\":\"at-plan-calculated\"")
                .contains("\"tenantId\":\"tn_1\"")
                .contains("\"planId\":\"" + id + "\"")
                .contains("\"version\":1");

        String outboxPayload = jdbcTemplate.queryForObject(
                "SELECT CAST(payload AS VARCHAR) FROM outbox_event WHERE event_type = 'flightplan.calculated' "
                        + "AND aggregate_id = ?", String.class, id);
        assertThat(outboxPayload).contains("\"event\":\"at-audit-event\"")
                .contains("\"action\":\"flightplan.calculated\"")
                .contains("\"resourceId\":\"" + id + "\"")
                .contains("\"tenantId\":\"tn_1\"")
                .contains("\"actorId\":\"usr_2\"");
    }

    @Test
    void draftCanBeEditedCalculatedVersionedArchivedAndExported() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(true, false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.result").doesNotExist())
                .andReturn();
        String id = extractId(createResult);
        verify(quotaClient, never()).consume(anyLong(), anyString(), anyString(), anyString());

        mockMvc.perform(get("/api/v1/flight-plans/" + id + "/ofp").with(dispatcher()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(patch("/api/v1/flight-plans/" + id)
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", "B-1001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.input.registration").value("B-1001"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        mockMvc.perform(post("/api/v1/flight-plans/" + id + "/recalculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "recalc-v1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.result.meta.version").value(1));
        ArgumentCaptor<String> recalcQuotaKey = ArgumentCaptor.forClass(String.class);
        verify(quotaClient).consume(eq(1L), recalcQuotaKey.capture(), eq("RECALCULATE"), anyString());
        assertThat(recalcQuotaKey.getValue()).isNotEqualTo("recalc-v1");

        mockMvc.perform(post("/api/v1/flight-plans/" + id + "/recalculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "recalc-v2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.result.meta.version").value(2));

        mockMvc.perform(get("/api/v1/flight-plans/" + id + "/versions").with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].version").value(2))
                .andExpect(jsonPath("$.data.items[0].triggerAction").value("RECALCULATE"))
                .andExpect(jsonPath("$.data.items[1].version").value(1))
                .andExpect(jsonPath("$.data.items[1].triggerAction").value("RECALCULATE"));

        mockMvc.perform(get("/api/v1/flight-plans/" + id + "/versions/1").with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.result.meta.version").value(1));

        mockMvc.perform(patch("/api/v1/flight-plans/" + id)
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", null)))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/v1/flight-plans/" + id + "/ofp")
                        .with(dispatcher()).param("format", "html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("text/html")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("DEMO DATA NOT FOR DISPATCH")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("ZSPD")));

        MvcResult pdfResult = mockMvc.perform(get("/api/v1/flight-plans/" + id + "/ofp")
                        .with(dispatcher()).param("format", "pdf").param("version", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("application/pdf")))
                .andReturn();
        byte[] pdf = pdfResult.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 8)).isEqualTo("%PDF-1.4");

        mockMvc.perform(delete("/api/v1/flight-plans/" + id).with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("计划已归档"));

        mockMvc.perform(get("/api/v1/flight-plans/" + id).with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        mockMvc.perform(post("/api/v1/flight-plans/" + id + "/recalculate").with(dispatcher()))
                .andExpect(status().isConflict());
    }

    @Test
    void draftDeleteIsLogicalAndHidesPlan() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(true, false, null)))
                .andExpect(status().isOk())
                .andReturn();
        String id = extractId(createResult);

        mockMvc.perform(delete("/api/v1/flight-plans/" + id).with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("草稿已删除"));

        mockMvc.perform(get("/api/v1/flight-plans/" + id).with(dispatcher()))
                .andExpect(status().isNotFound());
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan WHERE deleted = TRUE", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void quotaExceededReturns429WithoutPersistingPlan() throws Exception {
        doThrow(new ApiException(ErrorCode.QUOTA_EXCEEDED, "本月计算配额已用尽"))
                .when(quotaClient).consume(anyLong(), anyString(), anyString(), anyString());

        mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "quota-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(false, true, null)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        verify(navdataClient, never()).fetchContext(anyString(), anyString(), anyString(), anyString(), anyList());
        Integer plans = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(plans).isZero();
    }

    @Test
    void degradationAndDependencyFailuresAreMapped() throws Exception {
        when(aeroInfoClient.fetchBriefing(anyList(), anyList(), anyInt(), any()))
                .thenThrow(new ResourceAccessException("aero down"));
        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result.weather.stale").value(true))
                .andExpect(jsonPath("$.data.result.warnings[?(@.code == 'WEATHER_STALE')]").exists())
                .andExpect(jsonPath("$.data.result.warnings[?(@.code == 'NOTAM_UNAVAILABLE')]").exists());

        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenThrow(new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用"));
        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", null)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("NAVDATA_UNAVAILABLE"));
    }

    @Test
    void validationErrorsAndUnknownRegistrationAreReportedWithFields() throws Exception {
        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("routeText"));

        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inputJson("ZSPD", "ZBAA", "ZSPD A593 PUD ZBAA", "B-2001")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("registration"));

        String badRoute = inputJson("ZSPD", "ZBAA", "ZSPD A593 UNKNOWN ZBAA", null);
        mockMvc.perform(post("/api/v1/flight-plans/calculate")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badRoute))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("routeText"));
    }

    @Test
    void failedCalculationReleasesConsumedQuotaAndAllowsRetry() throws Exception {
        when(navdataClient.fetchContext(anyString(), anyString(), anyString(), anyString(), anyList()))
                .thenThrow(new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用"));
        String payload = createJson(false, true, null);

        mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "fail-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("NAVDATA_UNAVAILABLE"));

        verify(quotaClient).consume(eq(1L), anyString(), eq("CREATE"), anyString());
        verify(quotaClient).release(eq(1L), anyString(), eq("CREATE"), anyString());
        Integer plans = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(plans).isZero();
        Integer ledgerRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flight_plan_idempotency", Integer.class);
        assertThat(ledgerRows).isZero();

        doReturn(navdataContext()).when(navdataClient)
                .fetchContext(anyString(), anyString(), anyString(), anyString(), anyList());
        mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "fail-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        verify(quotaClient, times(2)).consume(eq(1L), anyString(), eq("CREATE"), anyString());
    }

    @Test
    void createIsIdempotentByKeyAndRejectsPayloadDrift() throws Exception {
        String payload = createJson(false, true, "B-1001");
        MvcResult first = mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "create-idem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andReturn();
        String id = extractId(first);

        mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "create-idem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.result.meta.version").value(1));

        verify(quotaClient, times(1)).consume(eq(1L), anyString(), eq("CREATE"), anyString());
        verify(navdataClient, times(1)).fetchContext(anyString(), anyString(), anyString(), anyString(), anyList());
        verify(aeroInfoClient, times(1)).fetchBriefing(anyList(), anyList(), anyInt(), any());
        Integer plans = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(plans).isEqualTo(1);

        mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .header("Idempotency-Key", "create-idem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(false, true, "B-1002")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        verify(quotaClient, times(1)).consume(eq(1L), anyString(), eq("CREATE"), anyString());
        Integer plansAfterDrift = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(plansAfterDrift).isEqualTo(1);
    }

    @Test
    void recalculateIsIdempotentAndScopedToPlan() throws Exception {
        String id = extractId(mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(true, false, null)))
                .andExpect(status().isOk())
                .andReturn());

        mockMvc.perform(post("/api/v1/flight-plans/" + id + "/recalculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "recalc-idem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));

        mockMvc.perform(post("/api/v1/flight-plans/" + id + "/recalculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "recalc-idem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));

        mockMvc.perform(get("/api/v1/flight-plans/" + id + "/versions").with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1));
        verify(quotaClient, times(1)).consume(eq(1L), anyString(), eq("RECALCULATE"), anyString());

        String otherId = extractId(mockMvc.perform(post("/api/v1/flight-plans")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson(true, false, null)))
                .andExpect(status().isOk())
                .andReturn());
        mockMvc.perform(post("/api/v1/flight-plans/" + otherId + "/recalculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "recalc-idem"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(get("/api/v1/flight-plans/" + otherId).with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.version").value(0));
        verify(quotaClient, times(1)).consume(eq(1L), anyString(), eq("RECALCULATE"), anyString());

        mockMvc.perform(post("/api/v1/flight-plans/" + id + "/recalculate")
                        .with(dispatcher())
                        .header("Idempotency-Key", "recalc-next"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));
    }

    @Test
    void listPaginationIsBounded() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/flight-plans")
                            .with(dispatcher())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createJson(false, true, "B-1001")))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/v1/flight-plans").with(dispatcher())
                        .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(2));

        mockMvc.perform(get("/api/v1/flight-plans").with(dispatcher())
                        .param("page", "2").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(1));

        mockMvc.perform(get("/api/v1/flight-plans").with(dispatcher())
                        .param("page", "10001").param("size", "20"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/flight-plans").with(dispatcher())
                        .param("page", "1").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private String firstPlanId() {
        return jdbcTemplate.queryForObject("SELECT public_id FROM flight_plan", String.class);
    }

    private static String extractId(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        int idx = body.indexOf("\"id\":\"fp_");
        int start = idx + 6;
        int end = body.indexOf('"', start);
        return body.substring(start, end);
    }
}
