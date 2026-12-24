package com.aerotally.flightplan.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.messaging.InMemoryMessagePublisher;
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
import com.aerotally.flightplan.outbox.OutboxRelay;
import com.aerotally.flightplan.service.CalcJobWorker;
import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "aerotally.outbox.scheduling-enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("memory")
class FlightplanBatchApiTest {

    private static final List<String> ALL_PERMISSIONS = List.of(
            "flightplan:read", "flightplan:create", "flightplan:update", "flightplan:delete", "flightplan:export");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryMessagePublisher messagePublisher;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private CalcJobWorker calcJobWorker;

    @MockBean
    private NavdataClient navdataClient;

    @MockBean
    private AeroInfoClient aeroInfoClient;

    @MockBean
    private QuotaClient quotaClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        messagePublisher.clear();
        jdbcTemplate.update("DELETE FROM calc_job");
        jdbcTemplate.update("DELETE FROM calc_failure");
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

    private static String itemJson(int payloadKg, Integer etopsMinutes) {
        String etd = Instant.now().plusSeconds(3600).toString();
        String etops = etopsMinutes == null ? "" : ",\n                    \"etopsMinutes\": " + etopsMinutes;
        return """
                {
                  "origin": "ZSPD",
                  "destination": "ZBAA",
                  "etdUtc": "%s",
                  "routeMode": "AIRWAY",
                  "routeText": "ZSPD A593 PUD ZBAA",
                  "aircraftType": "A320",
                  "payloadKg": %d,
                  "costIndex": 30,
                  "cruiseAltitudeFt": 33000,
                  "fuelPolicyId": "standard-jet",
                  "extraFuelKg": 0,
                  "alternateRadiusNm": 200%s
                }
                """.formatted(etd, payloadKg, etops);
    }

    private static String batchJson(Integer... etops) {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < etops.length; i++) {
            if (i > 0) {
                items.append(",");
            }
            items.append(itemJson(12000 + i * 1000, etops[i]));
        }
        return "{\"items\":[" + items + "]}";
    }

    private JsonNode getJob(String jobId, RequestPostProcessor actor) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/calc-jobs/" + jobId).with(actor))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).path("data");
    }

    private JsonNode awaitFinishedJob(String jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        JsonNode data = null;
        while (System.currentTimeMillis() < deadline) {
            data = getJob(jobId, dispatcher());
            String status = data.path("status").asText();
            if ("SUCCEEDED".equals(status) || "FAILED".equals(status)) {
                return data;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Calc job did not finish in time: " + (data == null ? jobId : data));
    }

    @Test
    void batchQueuesJobsAndWorkerCalculatesEachPlan() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/flight-plans/batch")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson(null, null)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.jobIds.length()").value(2))
                .andExpect(jsonPath("$.data.jobIds[0]")
                        .value(org.hamcrest.Matchers.matchesPattern("^cj_[1-9][0-9]*$")))
                .andReturn();
        JsonNode jobIds = objectMapper.readTree(createResult.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .path("data").path("jobIds");
        String firstJob = jobIds.get(0).asText();
        String secondJob = jobIds.get(1).asText();

        verify(quotaClient, never()).consume(anyLong(), anyString(), anyString(), anyString());
        JsonNode queued = getJob(firstJob, dispatcher());
        assertThat(queued.path("status").asText()).isEqualTo("QUEUED");
        assertThat(queued.has("planId")).isFalse();
        assertThat(queued.path("id").asText()).isEqualTo(firstJob);

        Integer outboxRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE event_type = 'calc.requested' AND topic = 'at-calc-requested' "
                        + "AND status = 'PENDING'", Integer.class);
        assertThat(outboxRows).isEqualTo(2);
        String payload = jdbcTemplate.queryForObject(
                "SELECT CAST(payload AS VARCHAR) FROM outbox_event WHERE aggregate_id = ?",
                String.class, firstJob);
        assertThat(payload).contains("\"event\":\"at-calc-requested\"")
                .contains("\"tenantId\":\"tn_1\"")
                .contains("\"actorId\":\"usr_2\"")
                .contains("\"jobId\":\"" + firstJob + "\"");

        assertThat(outboxRelay.relayPending()).isGreaterThanOrEqualTo(2);
        assertThat(messagePublisher.published("at-calc-requested")).hasSize(2);

        JsonNode firstDone = awaitFinishedJob(firstJob);
        JsonNode secondDone = awaitFinishedJob(secondJob);
        assertThat(firstDone.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(secondDone.path("status").asText()).isEqualTo("SUCCEEDED");
        String firstPlanId = firstDone.path("planId").asText();
        String secondPlanId = secondDone.path("planId").asText();
        assertThat(firstPlanId).matches("^fp_[1-9][0-9]*$");
        assertThat(secondPlanId).matches("^fp_[1-9][0-9]*$").isNotEqualTo(firstPlanId);
        assertThat(firstDone.path("startedAt").isTextual()).isTrue();
        assertThat(firstDone.path("finishedAt").isTextual()).isTrue();

        mockMvc.perform(get("/api/v1/flight-plans/" + firstPlanId).with(dispatcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.version").value(1));
        verify(quotaClient, times(2)).consume(eq(1L), anyString(), eq("CREATE"), anyString());

        mockMvc.perform(get("/api/v1/calc-jobs/" + firstJob)
                        .with(tenantJwt(2L, 9L, List.of("flightplan:read"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // Duplicate delivery of an already finished job is ignored.
        calcJobWorker.execute(firstJob);
        Integer planCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(planCount).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM calc_failure", Integer.class)).isZero();
    }

    @Test
    void batchValidationRejectsInvalidOrEmptyItemsBeforePersisting() throws Exception {
        mockMvc.perform(post("/api/v1/flight-plans/batch")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson(null, 30)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("items[1].etopsMinutes"));

        mockMvc.perform(post("/api/v1/flight-plans/batch")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        Integer jobs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM calc_job", Integer.class);
        Integer outboxRows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM outbox_event", Integer.class);
        assertThat(jobs).isZero();
        assertThat(outboxRows).isZero();
    }

    @Test
    void failedJobRecordsErrorCodeAndMessage() throws Exception {
        doThrow(new ApiException(ErrorCode.QUOTA_EXCEEDED, "本月计算配额已用尽"))
                .when(quotaClient).consume(anyLong(), anyString(), anyString(), anyString());
        MvcResult createResult = mockMvc.perform(post("/api/v1/flight-plans/batch")
                        .with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson((Integer) null)))
                .andExpect(status().isAccepted())
                .andReturn();
        String jobId = objectMapper.readTree(createResult.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .path("data").path("jobIds").get(0).asText();

        outboxRelay.relayPending();
        JsonNode failed = awaitFinishedJob(jobId);
        assertThat(failed.path("status").asText()).isEqualTo("FAILED");
        assertThat(failed.path("errorCode").asText()).isEqualTo("QUOTA_EXCEEDED");
        assertThat(failed.path("errorMessage").asText()).contains("配额");
        assertThat(failed.has("planId")).isFalse();
        assertThat(failed.path("finishedAt").isTextual()).isTrue();
        Integer plans = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM flight_plan", Integer.class);
        assertThat(plans).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM calc_failure", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT error_code FROM calc_failure WHERE tenant_id = 1", String.class))
                .isEqualTo("QUOTA_EXCEEDED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT message FROM calc_failure WHERE tenant_id = 1", String.class))
                .contains("配额");
    }

    @Test
    void batchAndJobEndpointsEnforceAuthPermissionsAndNotFound() throws Exception {
        mockMvc.perform(post("/api/v1/flight-plans/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson((Integer) null)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/flight-plans/batch")
                        .with(tenantJwt(1L, 2L, List.of("flightplan:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson((Integer) null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/calc-jobs/cj_999999"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/calc-jobs/cj_999999")
                        .with(tenantJwt(1L, 2L, List.of())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/calc-jobs/cj_999999").with(dispatcher()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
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
}
