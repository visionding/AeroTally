package com.aerotally.flightplan.web;

import com.aerotally.flightplan.client.AeroInfoClient;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.client.QuotaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class FlightplanInternalApiTest {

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
    void cleanTestPlans() {
        jdbcTemplate.update("DELETE FROM flight_plan_snapshot WHERE plan_id IN (SELECT id FROM flight_plan WHERE tenant_id = 1)");
        jdbcTemplate.update("DELETE FROM flight_plan_idempotency WHERE plan_id IN (SELECT id FROM flight_plan WHERE tenant_id = 1)");
        jdbcTemplate.update("DELETE FROM flight_plan WHERE tenant_id = 1");
    }

    private static RequestPostProcessor tenantJwt(long tenantId) {
        List<String> permissions = List.of("flightplan:read");
        return jwt().jwt(j -> j.subject("2")
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "north")
                        .claim("roles", List.of("TENANT_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private void insertPlan(String publicId, String planNo, String origin, String destination,
                            String status, boolean deleted, OffsetDateTime createdAt) {
        jdbcTemplate.update("""
                INSERT INTO flight_plan
                    (public_id, tenant_id, plan_no, origin_icao, destination_icao, aircraft_type,
                     etd_utc, input_json, status, current_version, created_by, created_at, updated_at, deleted)
                VALUES (?, 1, ?, ?, ?, 'A320', ?, '{}', ?, 1, 2, ?, ?, ?)
                """, publicId, planNo, origin, destination, createdAt.plusHours(2), status, createdAt, createdAt, deleted);
    }

    @Test
    void tenantPlanStatsCountsActivePlansAndReturnsRecentFive() throws Exception {
        OffsetDateTime base = OffsetDateTime.parse("2026-12-20T00:00:00Z");
        insertPlan("fp_stats_1", "FP-STATS-01", "ZSPD", "ZBAA", "DRAFT", false, base);
        insertPlan("fp_stats_2", "FP-STATS-02", "ZSPD", "ZGGG", "CALCULATED", false, base.plusHours(1));
        insertPlan("fp_stats_3", "FP-STATS-03", "ZBAA", "ZSPD", "CALCULATED", false, base.plusHours(2));
        insertPlan("fp_stats_4", "FP-STATS-04", "ZSPD", "ZUUU", "ARCHIVED", false, base.plusHours(3));
        insertPlan("fp_stats_5", "FP-STATS-05", "ZSPD", "ZLXY", "DRAFT", true, base.plusHours(4));
        insertPlan("fp_stats_6", "FP-STATS-06", "ZSPD", "ZPPP", "CALCULATED", false, base.plusHours(5));
        insertPlan("fp_stats_7", "FP-STATS-07", "ZSPD", "ZHHH", "DRAFT", false, base.plusHours(6));

        mockMvc.perform(get("/internal/v1/tenant-plan-stats").param("tenantId", "tn_1")
                        .with(tenantJwt(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.counts.draft").value(2))
                .andExpect(jsonPath("$.data.counts.calculated").value(3))
                .andExpect(jsonPath("$.data.recentPlans", hasSize(5)))
                .andExpect(jsonPath("$.data.recentPlans[0].planNo").value("FP-STATS-07"))
                .andExpect(jsonPath("$.data.recentPlans[0].id").value("fp_stats_7"))
                .andExpect(jsonPath("$.data.recentPlans[0].origin").value("ZSPD"))
                .andExpect(jsonPath("$.data.recentPlans[0].destination").value("ZHHH"))
                .andExpect(jsonPath("$.data.recentPlans[0].status").value("DRAFT"));

        mockMvc.perform(get("/internal/v1/tenant-plan-stats").param("tenantId", "tn_2")
                        .with(tenantJwt(1)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/internal/v1/tenant-plan-stats").param("tenantId", "bad")
                        .with(tenantJwt(1)))
                .andExpect(status().isBadRequest());
    }
}
