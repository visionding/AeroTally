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

@SpringBootTest(properties = "aerotally.outbox.scheduling-enabled=false")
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

    @BeforeEach
    void cleanTestPlans() {
        jdbcTemplate.update("DELETE FROM calc_job WHERE tenant_id = 1");
        jdbcTemplate.update("DELETE FROM calc_failure WHERE tenant_id = 1");
        jdbcTemplate.update("DELETE FROM flight_plan_snapshot WHERE plan_id IN (SELECT id FROM flight_plan WHERE tenant_id = 1)");
        jdbcTemplate.update("DELETE FROM flight_plan_idempotency WHERE plan_id IN (SELECT id FROM flight_plan WHERE tenant_id = 1)");
        jdbcTemplate.update("DELETE FROM flight_plan WHERE tenant_id = 1");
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

    @Test
    void opsCalcStatsAggregatesSnapshotsFailuresAndP95() throws Exception {
        OffsetDateTime base = OffsetDateTime.parse("2026-12-21T00:00:00Z");
        insertPlan("fp_ops_1", "FP-OPS-01", "ZSPD", "ZBAA", "CALCULATED", false, base);
        Long planId = jdbcTemplate.queryForObject(
                "SELECT id FROM flight_plan WHERE public_id = 'fp_ops_1'", Long.class);
        for (int version = 1; version <= 5; version++) {
            jdbcTemplate.update("""
                    INSERT INTO flight_plan_snapshot
                        (plan_id, tenant_id, version, trigger_action, triggered_by, navdata_cycle,
                         weather_snapshot_at, input_json, result_json, calculated_at, duration_ms)
                    VALUES (?, 1, ?, 'CREATE', 2, 'DEMO-2614', ?, '{}', '{}', ?, ?)
                    """, planId, version, base.plusMinutes(version), base.plusMinutes(version), version * 10L);
        }
        jdbcTemplate.update("""
                INSERT INTO calc_failure
                    (tenant_id, plan_id, plan_no, error_code, message, trace_id, occurred_at)
                VALUES (1, ?, 'FP-OPS-01', 'VALIDATION_ERROR', 'boom', 'trace-1', ?)
                """, planId, base.plusMinutes(6));
        jdbcTemplate.update("""
                INSERT INTO calc_job
                    (public_id, tenant_id, status, request_json, requested_by, created_at)
                VALUES ('cj_ops_q', 1, 'QUEUED', '{}', 2, ?)
                """, base.plusMinutes(7));
        jdbcTemplate.update("""
                INSERT INTO calc_job
                    (public_id, tenant_id, status, request_json, requested_by, created_at, started_at)
                VALUES ('cj_ops_r', 1, 'RUNNING', '{}', 2, ?, ?)
                """, base.plusMinutes(8), base.plusMinutes(8));

        mockMvc.perform(get("/internal/v1/ops/calc-stats")
                        .param("from", base.minusHours(1).toString())
                        .param("to", base.plusHours(1).toString())
                        .with(tenantJwt(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.queued").value(1))
                .andExpect(jsonPath("$.data.running").value(1))
                .andExpect(jsonPath("$.data.succeeded").value(5))
                .andExpect(jsonPath("$.data.failed").value(1))
                .andExpect(jsonPath("$.data.failureRate").value(0.1667))
                .andExpect(jsonPath("$.data.p95DurationMs").value(50))
                .andExpect(jsonPath("$.data.failures", hasSize(1)))
                .andExpect(jsonPath("$.data.failures[0].planId").value("fp_" + planId))
                .andExpect(jsonPath("$.data.failures[0].planNo").value("FP-OPS-01"))
                .andExpect(jsonPath("$.data.failures[0].errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.failures[0].traceId").value("trace-1"));

        mockMvc.perform(get("/internal/v1/ops/calc-stats")
                        .param("from", base.toString())
                        .param("to", base.toString())
                        .with(tenantJwt(1)))
                .andExpect(status().isBadRequest());
    }
}
