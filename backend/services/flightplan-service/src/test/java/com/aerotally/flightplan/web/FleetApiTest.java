package com.aerotally.flightplan.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.client.QuotaClient;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "aerotally.outbox.scheduling-enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("memory")
class FleetApiTest {

    private static final List<String> MANAGER_PERMISSIONS = List.of("fleet:read", "fleet:write");
    private static final List<String> VIEWER_PERMISSIONS = List.of("fleet:read");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private NavdataClient navdataClient;

    @MockBean
    private AeroInfoClient aeroInfoClient;

    @MockBean
    private QuotaClient quotaClient;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM aircraft_registration WHERE tenant_id IN (77, 88)");
    }

    private static RequestPostProcessor tenantJwt(long tenantId, long userId, List<String> permissions) {
        return jwt().jwt(j -> j.subject(String.valueOf(userId))
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "other")
                        .claim("roles", List.of("TENANT_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private static RequestPostProcessor manager(long tenantId) {
        return tenantJwt(tenantId, 2L, MANAGER_PERMISSIONS);
    }

    private static RequestPostProcessor viewer(long tenantId) {
        return tenantJwt(tenantId, 3L, VIEWER_PERMISSIONS);
    }

    private static String body(String registration, String aircraftTypeId, String status) {
        return """
                {
                  "registration": "%s",
                  "aircraftTypeId": "%s"%s
                }
                """.formatted(registration, aircraftTypeId,
                status == null ? "" : ",\n  \"status\": \"" + status + "\"");
    }

    private static String idOf(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        int idx = body.indexOf("\"id\":\"ac_");
        int start = idx + 6;
        int end = body.indexOf('"', start);
        return body.substring(start, end);
    }

    private String createAircraft(long tenantId, String registration, String aircraftTypeId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(tenantId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(registration, aircraftTypeId, null)))
                .andExpect(status().isOk())
                .andReturn();
        return idOf(result);
    }

    @Test
    void unauthenticatedAndReadOnlyRequestsAreControlledByPermissions() throws Exception {
        mockMvc.perform(get("/api/v1/fleet/aircraft"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(viewer(1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7001", "A320", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(patch("/api/v1/fleet/aircraft/ac_1")
                        .with(viewer(1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7001", "A320", "ACTIVE")))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/fleet/aircraft/ac_1").with(viewer(1L)))
                .andExpect(status().isForbidden());
    }

    @Test
    void listIsTenantScopedAndSupportsFilters() throws Exception {
        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(4))
                .andExpect(jsonPath("$.data.items[0].registration").value("B-1001"))
                .andExpect(jsonPath("$.data.items[0].id").value(matchesPattern("^ac_[1-9][0-9]*$")))
                .andExpect(jsonPath("$.data.items[*].registration").value(hasItem("B-3001")));

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(1L))
                        .param("aircraftTypeId", "A320"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[*].registration").value(
                        org.hamcrest.Matchers.containsInAnyOrder("B-1001", "B-1002")));

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(1L))
                        .param("status", "INACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(2L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].registration").value("B-9001"));

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(999L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(1L))
                        .param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("status"));
    }

    @Test
    void createValidatesFieldsAndTenantUniqueness() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7701", "A320", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(matchesPattern("^ac_[1-9][0-9]*$")))
                .andExpect(jsonPath("$.data.registration").value("B-7701"))
                .andExpect(jsonPath("$.data.aircraftTypeId").value("A320"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty())
                .andReturn();
        assertThat(idOf(result)).startsWith("ac_");
        verify(navdataClient).validateAircraftType("A320");

        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7701", "A320", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // The same registration is valid in another tenant.
        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(88L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7701", "A320", null)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B_1", "A320", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("registration"));

        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-TOOLONGREG", "A320", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("registration"));

        doThrow(new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue("aircraftTypeId", "机型不存在"))))
                .when(navdataClient).validateAircraftType("A999");
        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7702", "A999", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("aircraftTypeId"));

        doThrow(new ApiException(ErrorCode.NAVDATA_UNAVAILABLE, "导航数据服务暂不可用"))
                .when(navdataClient).validateAircraftType("B738");
        mockMvc.perform(post("/api/v1/fleet/aircraft")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7703", "B738", null)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("NAVDATA_UNAVAILABLE"));
    }

    @Test
    void updateChangesFieldsAndEnforcesTenantScopeAndUniqueness() throws Exception {
        String id = createAircraft(77L, "B-7701", "A320");
        createAircraft(77L, "B-7702", "A320");

        mockMvc.perform(patch("/api/v1/fleet/aircraft/" + id)
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("B-7703", "B738", "INACTIVE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.registration").value("B-7703"))
                .andExpect(jsonPath("$.data.aircraftTypeId").value("B738"))
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));
        verify(navdataClient).validateAircraftType("B738");

        // Partial update keeps untouched fields.
        mockMvc.perform(patch("/api/v1/fleet/aircraft/" + id)
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registration").value("B-7703"))
                .andExpect(jsonPath("$.data.aircraftTypeId").value("B738"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(patch("/api/v1/fleet/aircraft/" + id)
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registration\":\"B-7702\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(patch("/api/v1/fleet/aircraft/" + id)
                        .with(manager(88L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(patch("/api/v1/fleet/aircraft/ac_999999")
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/fleet/aircraft/" + id)
                        .with(manager(77L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registration\":\"X\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("registration"));
    }

    @Test
    void deleteSoftDeactivatesAndIsTenantScoped() throws Exception {
        String id = createAircraft(77L, "B-7701", "A320");

        mockMvc.perform(delete("/api/v1/fleet/aircraft/" + id).with(manager(77L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value(containsString("停用")));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aircraft_registration WHERE tenant_id = 77 AND status = 'INACTIVE'",
                Integer.class);
        assertThat(rows).isEqualTo(1);

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(77L)).param("status", "INACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(id));

        mockMvc.perform(get("/api/v1/fleet/aircraft").with(viewer(77L)).param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        // Repeated deactivation is idempotent.
        mockMvc.perform(delete("/api/v1/fleet/aircraft/" + id).with(manager(77L)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/fleet/aircraft/" + id).with(manager(88L)))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/fleet/aircraft/ac_999999").with(manager(77L)))
                .andExpect(status().isNotFound());
    }
}
