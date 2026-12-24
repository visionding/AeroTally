package com.aerotally.navdata.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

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
class NavdataApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/airports"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "flightplan:read")
    void missingNavdataPermissionIsForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/airports"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void airportsCanBeSearchedAndReadWithRunways() throws Exception {
        mockMvc.perform(get("/api/v1/airports").param("q", "PVG").param("page", "1").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.items[0].icao").value("ZSPD"));

        mockMvc.perform(get("/api/v1/airports/ZSPD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icao").value("ZSPD"))
                .andExpect(jsonPath("$.data.name").value("上海浦东国际机场"))
                .andExpect(jsonPath("$.data.runways", hasSize(2)));

        mockMvc.perform(get("/api/v1/airports/XXXX"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void airwaysAndWaypointsCanBeSearchedAndRead() throws Exception {
        mockMvc.perform(get("/api/v1/airways").param("q", "A593"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value("aw_1"))
                .andExpect(jsonPath("$.data.items[0].designator").value("A593"))
                .andExpect(jsonPath("$.data.items[0].segmentCount").value(2));

        mockMvc.perform(get("/api/v1/airways/aw_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("aw_1"))
                .andExpect(jsonPath("$.data.segments", hasSize(2)))
                .andExpect(jsonPath("$.data.segments[0].fromIdent").value("ZSPD"))
                .andExpect(jsonPath("$.data.segments[0].toIdent").value("PUD"));

        mockMvc.perform(get("/api/v1/airways/aw_999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/api/v1/airways/not-an-airway"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/waypoints").param("q", "PUD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].ident").value("PUD"))
                .andExpect(jsonPath("$.data.items[0].type").value("FIX"));

        mockMvc.perform(get("/api/v1/waypoints").param("page", "1").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.items", hasSize(10)));

        mockMvc.perform(get("/api/v1/waypoints").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void aircraftTypesFuelPoliciesAndCycleAreAvailable() throws Exception {
        mockMvc.perform(get("/api/v1/aircraft-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(5)))
                .andExpect(jsonPath("$.data.items[*].id", hasItem("A320")))
                .andExpect(jsonPath("$.data.items[?(@.id == 'A320')].runwayLenM", hasItem(1800)));

        mockMvc.perform(get("/api/v1/fuel-policies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[?(@.id == 'standard-jet')].contingencyPct", hasItem(5)))
                .andExpect(jsonPath("$.data.items[?(@.id == 'standard-jet')].taxiMin", hasItem(15)))
                .andExpect(jsonPath("$.data.items[?(@.id == 'standard-jet')].taxiKg", hasItem(220)));

        mockMvc.perform(get("/api/v1/navdata/cycle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.airacCode").value("DEMO-2614"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void opsCycleRequiresAuthenticationAndReturnsActiveCycleCounts() throws Exception {
        mockMvc.perform(get("/internal/v1/ops/cycle"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void opsCycleReturnsActiveCycleAndReferenceDataCounts() throws Exception {
        mockMvc.perform(get("/internal/v1/ops/cycle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.airacCode").value("DEMO-2614"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.counts.airports").value(35))
                .andExpect(jsonPath("$.data.counts.runways").isNumber())
                .andExpect(jsonPath("$.data.counts.waypoints").isNumber())
                .andExpect(jsonPath("$.data.counts.airways").isNumber())
                .andExpect(jsonPath("$.data.counts.aircraftTypes").value(5))
                .andExpect(jsonPath("$.data.counts.fuelPolicies").value(3))
                .andExpect(jsonPath("$.data.generatedAt").exists());
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void calcContextResolvesAirportsRoutePointsAirwaysAircraftAndPolicy() throws Exception {
        String body = """
                {
                  "origin": "ZSPD",
                  "destination": "ZBAA",
                  "aircraftType": "A320",
                  "fuelPolicyId": "standard-jet",
                  "routeTokens": ["ZSPD", "A593", "PUD", "ZBAA"]
                }
                """;
        mockMvc.perform(post("/internal/v1/calc-context")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.navdataCycle").value("DEMO-2614"))
                .andExpect(jsonPath("$.data.aircraftType.id").value("A320"))
                .andExpect(jsonPath("$.data.fuelPolicy.id").value("standard-jet"))
                .andExpect(jsonPath("$.data.airports", hasSize(35)))
                .andExpect(jsonPath("$.data.routePoints[?(@.ident == 'PUD')].type", hasItem("WAYPOINT")))
                .andExpect(jsonPath("$.data.routePoints[?(@.ident == 'ZSPD')].type", hasItem("AIRPORT")))
                .andExpect(jsonPath("$.data.airways[0].designator").value("A593"))
                .andExpect(jsonPath("$.data.airways[0].segments", hasSize(2)))
                .andExpect(jsonPath("$.data.airways[0].segments[0].fromIdent").value("ZSPD"))
                .andExpect(jsonPath("$.data.airways[0].segments[0].toIdent").value("PUD"));
    }

    @Test
    @WithMockUser(authorities = "navdata:read")
    void calcContextReturnsNotFoundForUnknownReferences() throws Exception {
        String body = """
                {
                  "origin": "XXXX",
                  "destination": "ZBAA",
                  "aircraftType": "A320",
                  "fuelPolicyId": "standard-jet"
                }
                """;
        mockMvc.perform(post("/internal/v1/calc-context")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(is("NOT_FOUND")));
    }
}
