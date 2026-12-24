package com.aerotally.navdata.web;

import com.aerotally.navdata.generated.model.AiracCycleList;
import com.aerotally.navdata.generated.model.AiracCycleSummary;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class NavdataAdminApiTest {

    private static final String VALID_IMPORT_BODY = """
            {
              "airports": [
                {
                  "icao": "ZTST",
                  "iata": "TST",
                  "name": "测试机场",
                  "city": "测试",
                  "country": "CN",
                  "lat": 30.0,
                  "lon": 120.0,
                  "elevationFt": 10,
                  "tz": "Asia/Shanghai",
                  "runways": [
                    {"designator": "09", "lengthM": 3000, "headingDeg": 90, "surface": "CONCRETE", "ils": true}
                  ]
                }
              ],
              "waypoints": [
                {"ident": "TSTWP", "lat": 30.1, "lon": 120.1, "type": "FIX", "region": "CN"}
              ],
              "airways": [
                {
                  "designator": "TST1",
                  "type": "RNAV",
                  "lowerFt": 3000,
                  "upperFt": 30000,
                  "segments": [
                    {"seq": 1, "fromIdent": "ZTST", "toIdent": "TSTWP", "distanceNm": 10.5, "routeType": "RNAV"}
                  ]
                }
              ]
            }
            """;

    private static final String INVALID_IMPORT_BODY = """
            {
              "airports": [
                {"icao": "BAD", "name": "x", "city": "x", "country": "CN", "lat": 30, "lon": 120, "elevationFt": 0}
              ],
              "waypoints": [
                {"ident": "TSTWP", "lat": 30, "lon": 120},
                {"ident": "TSTWP", "lat": 30, "lon": 120}
              ],
              "airways": [
                {"designator": "TST1", "segments": []}
              ]
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void airportsCanBeCreatedUpdatedAndValidated() throws Exception {
        String createBody = """
                {
                  "icao": "ZTST",
                  "iata": "TST",
                  "name": "测试机场",
                  "city": "测试",
                  "country": "CN",
                  "lat": 30.0,
                  "lon": 120.0,
                  "elevationFt": 10,
                  "tz": "Asia/Shanghai",
                  "runways": [
                    {"designator": "09", "lengthM": 3000, "headingDeg": 90, "surface": "CONCRETE", "ils": true}
                  ]
                }
                """;
        mockMvc.perform(post("/api/v1/airports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.icao").value("ZTST"))
                .andExpect(jsonPath("$.data.iata").value("TST"))
                .andExpect(jsonPath("$.data.runways", hasSize(1)))
                .andExpect(jsonPath("$.data.runways[0].designator").value("09"));

        mockMvc.perform(post("/api/v1/airports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        String updateBody = """
                {
                  "icao": "ZTST",
                  "name": "测试机场更新",
                  "city": "测试",
                  "country": "CN",
                  "lat": 30.5,
                  "lon": 120.5,
                  "elevationFt": 20,
                  "runways": [
                    {"designator": "09", "lengthM": 3200, "ils": true},
                    {"designator": "27", "lengthM": 3200, "ils": false}
                  ]
                }
                """;
        mockMvc.perform(put("/api/v1/airports/ZTST")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("测试机场更新"))
                .andExpect(jsonPath("$.data.iata").doesNotExist())
                .andExpect(jsonPath("$.data.runways", hasSize(2)))
                .andExpect(jsonPath("$.data.runways[*].designator", hasItem("27")));

        mockMvc.perform(get("/api/v1/airports/ZTST"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.runways", hasSize(2)));

        String mismatchBody = updateBody.replace("\"icao\": \"ZTST\"", "\"icao\": \"ZZZZ\"");
        mockMvc.perform(put("/api/v1/airports/ZTST")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mismatchBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        String invalidRunwayBody = createBody.replace("\"icao\": \"ZTST\"", "\"icao\": \"ZYST\"")
                .replace("\"lengthM\": 3000", "\"lengthM\": 100");
        mockMvc.perform(post("/api/v1/airports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidRunwayBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(put("/api/v1/airports/ZZZZ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody.replace("\"icao\": \"ZTST\"", "\"icao\": \"ZZZZ\"")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void waypointsCanBeCreatedAndUpdated() throws Exception {
        String createBody = """
                {"ident": "TST01", "lat": 30.1234, "lon": 120.4567, "type": "FIX", "region": "CN"}
                """;
        mockMvc.perform(post("/api/v1/waypoints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ident").value("TST01"))
                .andExpect(jsonPath("$.data.type").value("FIX"))
                .andExpect(jsonPath("$.data.region").value("CN"));

        mockMvc.perform(post("/api/v1/waypoints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(put("/api/v1/waypoints/TST01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat": 31.5, "lon": 121.5, "type": "VOR"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ident").value("TST01"))
                .andExpect(jsonPath("$.data.type").value("VOR"))
                .andExpect(jsonPath("$.data.region").doesNotExist());

        mockMvc.perform(put("/api/v1/waypoints/NOPE1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat": 31.5, "lon": 121.5}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(post("/api/v1/waypoints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ident": "bad!", "lat": 31.5, "lon": 121.5}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void airwaysCanBeCreatedUpdatedAndSegmentsReplaced() throws Exception {
        String createBody = """
                {
                  "designator": "TST1",
                  "type": "RNAV",
                  "lowerFt": 4000,
                  "upperFt": 30000,
                  "segments": [
                    {"seq": 1, "fromIdent": "ZSPD", "toIdent": "TST01", "distanceNm": 20.5, "routeType": "RNAV"},
                    {"seq": 2, "fromIdent": "TST01", "toIdent": "ZBAA", "distanceNm": 30.0, "routeType": "RNAV"}
                  ]
                }
                """;
        MvcResult created = mockMvc.perform(post("/api/v1/airways")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id", startsWith("aw_")))
                .andExpect(jsonPath("$.data.designator").value("TST1"))
                .andExpect(jsonPath("$.data.segments", hasSize(2)))
                .andReturn();
        JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
        String airwayId = createdJson.path("data").path("id").asText();

        mockMvc.perform(post("/api/v1/airways")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(put("/api/v1/airways/" + airwayId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "designator": "TST2",
                                  "type": "RNAV",
                                  "lowerFt": 5000,
                                  "upperFt": 40000,
                                  "segments": [
                                    {"seq": 1, "fromIdent": "ZSPD", "toIdent": "ZBAA", "distanceNm": 600.0}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(airwayId))
                .andExpect(jsonPath("$.data.designator").value("TST2"))
                .andExpect(jsonPath("$.data.lowerFt").value(5000))
                .andExpect(jsonPath("$.data.segments", hasSize(1)))
                .andExpect(jsonPath("$.data.segments[0].routeType").value("RNAV"));

        mockMvc.perform(get("/api/v1/airways/" + airwayId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.designator").value("TST2"))
                .andExpect(jsonPath("$.data.segments", hasSize(1)));

        mockMvc.perform(put("/api/v1/airways/" + airwayId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "designator": "TST2",
                                  "segments": [
                                    {"seq": 1, "fromIdent": "ZSPD", "toIdent": "ZBAA", "distanceNm": 10},
                                    {"seq": 1, "fromIdent": "ZBAA", "toIdent": "ZSPD", "distanceNm": 10}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(put("/api/v1/airways/aw_999999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "designator": "TST3",
                                  "segments": [
                                    {"seq": 1, "fromIdent": "ZSPD", "toIdent": "ZBAA", "distanceNm": 10}
                                  ]
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void aircraftTypesCanBeCreatedUpdatedAndValidated() throws Exception {
        String createBody = """
                {
                  "icaoCode": "E190",
                  "name": "Embraer E190",
                  "category": "NARROW_BODY",
                  "tasKt": 440,
                  "fuelFlowKgH": 2100,
                  "mtowKg": 51800,
                  "mlwKg": 44000,
                  "mzfwKg": 40000,
                  "dowKg": 28000,
                  "maxFuelKg": 13000,
                  "runwayLenM": 1600
                }
                """;
        mockMvc.perform(post("/api/v1/aircraft-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value("E190"))
                .andExpect(jsonPath("$.data.icaoCode").value("E190"))
                .andExpect(jsonPath("$.data.runwayLenM").value(1600));

        mockMvc.perform(post("/api/v1/aircraft-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        String invalidBody = createBody.replace("\"E190\"", "\"E191\"")
                .replace("\"mlwKg\": 44000", "\"mlwKg\": 20000");
        mockMvc.perform(post("/api/v1/aircraft-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(put("/api/v1/aircraft-types/E190")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody
                                .replace("\"E190\"", "\"E195\"")
                                .replace("Embraer E190", "Embraer E195")
                                .replace("\"runwayLenM\": 1600", "\"runwayLenM\": 1800")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("E190"))
                .andExpect(jsonPath("$.data.icaoCode").value("E195"))
                .andExpect(jsonPath("$.data.name").value("Embraer E195"))
                .andExpect(jsonPath("$.data.runwayLenM").value(1800));

        mockMvc.perform(put("/api/v1/aircraft-types/E190")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody.replace("\"E190\"", "\"A320\"")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(put("/api/v1/aircraft-types/NOPE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody.replace("\"E190\"", "\"NOPE\"")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void fuelPoliciesCanBeCreatedUpdatedAndValidated() throws Exception {
        String createBody = """
                {
                  "name": "测试政策",
                  "contingencyPct": 5,
                  "finalReserveMin": 45,
                  "holdingFlowKgH": 2400,
                  "taxiKg": 220,
                  "taxiMin": 20,
                  "tankeringEnabled": false
                }
                """;
        MvcResult created = mockMvc.perform(post("/api/v1/fuel-policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id", startsWith("fp_")))
                .andExpect(jsonPath("$.data.name").value("测试政策"))
                .andExpect(jsonPath("$.data.taxiMin").value(20))
                .andExpect(jsonPath("$.data.tankeringEnabled").value(false))
                .andReturn();
        String id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(put("/api/v1/fuel-policies/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "测试政策更新",
                                  "contingencyPct": 8.5,
                                  "finalReserveMin": 60,
                                  "holdingFlowKgH": 2600,
                                  "taxiKg": 250,
                                  "tankeringEnabled": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.name").value("测试政策更新"))
                .andExpect(jsonPath("$.data.contingencyPct").value(8.5))
                .andExpect(jsonPath("$.data.finalReserveMin").value(60))
                .andExpect(jsonPath("$.data.taxiMin").value(15))
                .andExpect(jsonPath("$.data.tankeringEnabled").value(true));

        mockMvc.perform(post("/api/v1/fuel-policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody.replace("\"contingencyPct\": 5", "\"contingencyPct\": 101")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/v1/fuel-policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody.replace("\"holdingFlowKgH\": 2400", "\"holdingFlowKgH\": 0")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(put("/api/v1/fuel-policies/fp_unknown")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void writeEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/airports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/airac/cycles"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void writeEndpointsRequireNavdataWriteAuthority() throws Exception {
        mockMvc.perform(post("/api/v1/airports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "icao": "ZTST",
                                  "name": "测试机场",
                                  "city": "测试",
                                  "country": "CN",
                                  "lat": 30.0,
                                  "lon": 120.0,
                                  "elevationFt": 10
                                }
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/waypoints/TST01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lat": 31.5, "lon": 121.5}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/airac/cycles/cy_1/publish"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/aircraft-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "icaoCode": "E190",
                                  "name": "Embraer E190",
                                  "category": "NARROW_BODY",
                                  "tasKt": 440,
                                  "fuelFlowKgH": 2100,
                                  "mtowKg": 51800,
                                  "mlwKg": 44000,
                                  "mzfwKg": 40000,
                                  "dowKg": 28000,
                                  "maxFuelKg": 13000,
                                  "runwayLenM": 1600
                                }
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/fuel-policies/standard-jet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "标准喷气机",
                                  "contingencyPct": 5,
                                  "finalReserveMin": 45,
                                  "holdingFlowKgH": 2400,
                                  "taxiKg": 220,
                                  "tankeringEnabled": false
                                }
                                """))
                .andExpect(status().isForbidden());
        importFile("2613", "2027-02-04T00:00:00Z", "2027-03-04T00:00:00Z", "sample.json", VALID_IMPORT_BODY)
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void airacImportValidationFailureIsRecordedWithoutCreatingDraftCycle() throws Exception {
        MvcResult result = importFile("2611", "2027-01-07T00:00:00Z", "2027-02-04T00:00:00Z",
                "invalid.json", INVALID_IMPORT_BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.processed").value(4))
                .andExpect(jsonPath("$.data.failed").value(3))
                .andExpect(jsonPath("$.data.errors", hasSize(3)))
                .andExpect(jsonPath("$.data.errors[0].field").value("airports[1].icao"))
                .andReturn();
        String jobId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asText();
        assertThat(jobId).startsWith("imp_");

        mockMvc.perform(get("/api/v1/airac/imports/" + jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errors", hasSize(3)));

        List<AiracCycleSummary> cycles = listCycles();
        assertThat(cycles).noneMatch(cycle -> "2611".equals(cycle.getAiracCode()));
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void airacImportPublishAppliesStagedDataAndSwitchesActiveCycle() throws Exception {
        List<AiracCycleSummary> initial = listCycles();
        AiracCycleSummary original = initial.stream()
                .filter(cycle -> "DEMO-2614".equals(cycle.getAiracCode()))
                .findFirst()
                .orElseThrow();
        assertThat(original.getStatus()).isEqualTo(AiracCycleSummary.StatusEnum.ACTIVE);
        assertThat(original.getAirports()).isEqualTo(35);
        assertThat(original.getAirways()).isEqualTo(80);
        assertThat(original.getWaypoints()).isEqualTo(300);

        MvcResult imported = importFile("2612", "2027-02-04T00:00:00Z", "2027-03-04T00:00:00Z",
                "sample.json", VALID_IMPORT_BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.processed").value(3))
                .andExpect(jsonPath("$.data.failed").value(0))
                .andExpect(jsonPath("$.data.errors", hasSize(0)))
                .andReturn();
        String jobId = objectMapper.readTree(imported.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(get("/api/v1/airac/imports/" + jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        AiracCycleSummary draft = listCycles().stream()
                .filter(cycle -> "2612".equals(cycle.getAiracCode()))
                .findFirst()
                .orElseThrow();
        assertThat(draft.getStatus()).isEqualTo(AiracCycleSummary.StatusEnum.DRAFT);
        assertThat(draft.getAirports()).isEqualTo(1);
        assertThat(draft.getAirways()).isEqualTo(1);
        assertThat(draft.getWaypoints()).isEqualTo(1);

        mockMvc.perform(post("/api/v1/airac/cycles/" + draft.getId() + "/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(draft.getId()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.airports").value(36))
                .andExpect(jsonPath("$.data.airways").value(81))
                .andExpect(jsonPath("$.data.waypoints").value(301))
                .andExpect(jsonPath("$.data.publishedAt").exists());

        List<AiracCycleSummary> afterPublish = listCycles();
        assertThat(afterPublish).filteredOn(cycle -> "DEMO-2614".equals(cycle.getAiracCode()))
                .singleElement()
                .extracting(AiracCycleSummary::getStatus)
                .isEqualTo(AiracCycleSummary.StatusEnum.EXPIRED);
        assertThat(afterPublish).filteredOn(cycle -> "2612".equals(cycle.getAiracCode()))
                .singleElement()
                .extracting(AiracCycleSummary::getStatus)
                .isEqualTo(AiracCycleSummary.StatusEnum.ACTIVE);

        mockMvc.perform(get("/api/v1/navdata/cycle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.airacCode").value("2612"));
        mockMvc.perform(get("/api/v1/airports/ZTST"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("测试机场"))
                .andExpect(jsonPath("$.data.runways", hasSize(1)));
        mockMvc.perform(get("/api/v1/waypoints").param("q", "TSTWP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(get("/api/v1/airways").param("q", "TST1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].segmentCount").value(1));
        mockMvc.perform(get("/internal/v1/ops/cycle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.airacCode").value("2612"))
                .andExpect(jsonPath("$.data.counts.airports").value(36));

        mockMvc.perform(post("/api/v1/airac/cycles/" + draft.getId() + "/publish"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        importFile("2612", "2027-02-04T00:00:00Z", "2027-03-04T00:00:00Z", "again.json", VALID_IMPORT_BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mockMvc.perform(post("/api/v1/airac/cycles/cy_999999/publish"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @WithMockUser(authorities = {"navdata:read", "navdata:write"})
    void airacImportRejectsInvalidParametersAndFiles() throws Exception {
        importFile("abc", "2027-02-04T00:00:00Z", "2027-03-04T00:00:00Z", "sample.json", VALID_IMPORT_BODY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        importFile("2613", "2027-03-04T00:00:00Z", "2027-02-04T00:00:00Z", "sample.json", VALID_IMPORT_BODY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        importFile("2613", "2027-02-04T00:00:00Z", "2027-03-04T00:00:00Z", "sample.txt", VALID_IMPORT_BODY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        importFile("2613", "2027-02-04T00:00:00Z", "2027-03-04T00:00:00Z", "broken.json", "{not-json")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.errors[0].field").value("file"));

        mockMvc.perform(multipart("/api/v1/airac/imports")
                        .param("airacCode", "2613")
                        .param("effectiveFrom", "2027-02-04T00:00:00Z")
                        .param("effectiveTo", "2027-03-04T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/airac/imports/not-an-import"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private org.springframework.test.web.servlet.ResultActions importFile(
            String airacCode, String effectiveFrom, String effectiveTo, String filename, String content)
            throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, MediaType.APPLICATION_JSON_VALUE, content.getBytes(StandardCharsets.UTF_8));
        return mockMvc.perform(multipart("/api/v1/airac/imports")
                .file(file)
                .param("airacCode", airacCode)
                .param("effectiveFrom", effectiveFrom)
                .param("effectiveTo", effectiveTo));
    }

    private List<AiracCycleSummary> listCycles() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/airac/cycles"))
                .andExpect(status().isOk())
                .andReturn();
        AiracCycleList list = objectMapper.readValue(result.getResponse().getContentAsString(),
                com.aerotally.navdata.generated.model.AiracCycleListResult.class).getData();
        return list.getItems();
    }
}
