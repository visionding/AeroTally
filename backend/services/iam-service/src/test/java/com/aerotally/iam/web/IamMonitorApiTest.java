package com.aerotally.iam.web;

import com.aerotally.iam.client.MonitorOpsClient;
import com.aerotally.iam.client.MonitorOpsClient.CalcFailureData;
import com.aerotally.iam.client.MonitorOpsClient.CalcStatsData;
import com.aerotally.iam.client.MonitorOpsClient.CycleCountsData;
import com.aerotally.iam.client.MonitorOpsClient.CycleData;
import com.aerotally.iam.client.MonitorOpsClient.SyncJobData;
import com.aerotally.iam.client.MonitorOpsClient.SyncRunsData;
import com.aerotally.iam.client.ServiceHealthClient;
import com.aerotally.iam.client.ServiceHealthClient.ServiceHealth;
import com.aerotally.iam.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamMonitorApiTest {

    private static final OffsetDateTime FIXED = OffsetDateTime.parse("2026-12-24T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditLogService auditLogService;

    @MockBean
    private MonitorOpsClient opsClient;

    @MockBean
    private ServiceHealthClient healthClient;

    private static RequestPostProcessor jwtWithPermissions(List<String> permissions, boolean platformAdmin,
                                                           Long tenantId) {
        return jwt().jwt(j -> {
                    j.subject("1")
                            .claim("roles", List.of(platformAdmin ? "PLATFORM_ADMIN" : "TENANT_ADMIN"))
                            .claim("permissions", permissions)
                            .claim("isPlatformAdmin", platformAdmin);
                    if (tenantId != null) {
                        j.claim("tenantId", tenantId).claim("tenantCode", "demo");
                    }
                })
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private static RequestPostProcessor monitorJwt() {
        return jwtWithPermissions(List.of("monitor:read"), true, null);
    }

    private void stubAllAvailable() {
        lenient().when(opsClient.fetchCalcStats(any(), any())).thenReturn(new CalcStatsData(
                FIXED.minusHours(24), FIXED, 3, 1, 2, 1, 0.3333, 420,
                List.of(new CalcFailureData("fp_1", "FP-1", "VALIDATION_ERROR", "bad", "trace-9", FIXED)), true));
        lenient().when(opsClient.fetchSyncRuns(anyInt())).thenReturn(new SyncRunsData(List.of(
                new SyncJobData("sr_1", "WEATHER", "MOCK", "SUCCESS", FIXED, FIXED.minusSeconds(1), FIXED,
                        12, 2, 0, 0)), true));
        lenient().when(opsClient.fetchCycle()).thenReturn(new CycleData("DEMO-2614", null, null, "ACTIVE", null,
                new CycleCountsData(35, 70, 10, 5, 5, 3), true));
        lenient().when(healthClient.probeAll()).thenReturn(List.of(
                new ServiceHealth("gateway-service", "UP", 5, FIXED, null),
                new ServiceHealth("iam-service", "UP", 6, FIXED, null),
                new ServiceHealth("navdata-service", "UP", 7, FIXED, null),
                new ServiceHealth("aero-info-service", "UP", 8, FIXED, null),
                new ServiceHealth("flightplan-service", "DOWN", 500, FIXED, "timeout")));
    }

    @Test
    void dashboardSummaryAggregatesKpisServicesJobsCycleAndAudit() throws Exception {
        stubAllAvailable();
        auditLogService.record(1L, 1L, "tenant.updated", "tenant", "tn_1", "SUCCESS", Map.of("k", "v"));

        mockMvc.perform(get("/api/v1/admin/dashboard/summary").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.kpis.tenantsTotal").value(2))
                .andExpect(jsonPath("$.data.kpis.tenantsActive").value(2))
                .andExpect(jsonPath("$.data.kpis.usersActive").value(4))
                .andExpect(jsonPath("$.data.kpis.calcUsedThisMonth").value(0))
                .andExpect(jsonPath("$.data.kpis.calcQuotaThisMonth").value(200))
                .andExpect(jsonPath("$.data.kpis.calcSucceeded24h").value(2))
                .andExpect(jsonPath("$.data.kpis.calcFailed24h").value(1))
                .andExpect(jsonPath("$.data.kpis.calcFailureRate24h").value(0.3333))
                .andExpect(jsonPath("$.data.kpis.calcP95DurationMs24h").value(420))
                .andExpect(jsonPath("$.data.services.length()").value(5))
                .andExpect(jsonPath("$.data.services[0].name").value("gateway-service"))
                .andExpect(jsonPath("$.data.services[0].status").value("UP"))
                .andExpect(jsonPath("$.data.services[4].status").value("DOWN"))
                .andExpect(jsonPath("$.data.recentJobs.length()").value(1))
                .andExpect(jsonPath("$.data.recentJobs[0].id").value("sr_1"))
                .andExpect(jsonPath("$.data.recentJobs[0].dataset").value("WEATHER"))
                .andExpect(jsonPath("$.data.recentJobs[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.activeCycle.airacCode").value("DEMO-2614"))
                .andExpect(jsonPath("$.data.activeCycle.counts.airports").value(35))
                .andExpect(jsonPath("$.data.recentAudit[0].action").value("tenant.updated"))
                .andExpect(jsonPath("$.data.degradedSections.length()").value(0))
                .andExpect(jsonPath("$.data.generatedAt").exists());
    }

    @Test
    void dashboardSummaryDegradesWhenUpstreamUnavailable() throws Exception {
        lenient().when(opsClient.fetchCalcStats(any(), any()))
                .thenReturn(CalcStatsData.unavailable(FIXED.minusHours(24), FIXED));
        lenient().when(opsClient.fetchSyncRuns(anyInt())).thenReturn(SyncRunsData.unavailable());
        lenient().when(opsClient.fetchCycle()).thenReturn(CycleData.unavailable());
        lenient().when(healthClient.probeAll()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/admin/dashboard/summary").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpis.calcSucceeded24h").value(0))
                .andExpect(jsonPath("$.data.kpis.calcFailed24h").value(0))
                .andExpect(jsonPath("$.data.services.length()").value(0))
                .andExpect(jsonPath("$.data.recentJobs.length()").value(0))
                .andExpect(jsonPath("$.data.activeCycle").doesNotExist())
                .andExpect(jsonPath("$.data.degradedSections.length()").value(3))
                .andExpect(jsonPath("$.data.degradedSections[0]").value("CALC_STATS"))
                .andExpect(jsonPath("$.data.degradedSections[1]").value("SYNC_RUNS"))
                .andExpect(jsonPath("$.data.degradedSections[2]").value("AIRAC"));
    }

    @Test
    void monitorEndpointsRequireMonitorRead() throws Exception {
        mockMvc.perform(get("/api/v1/monitor/overview"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/monitor/overview")
                        .with(jwtWithPermissions(List.of("subscription:read"), false, 1L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")
                        .with(jwtWithPermissions(List.of("tenant:manage"), true, null)))
                .andExpect(status().isForbidden());
    }

    @Test
    void monitorOverviewServicesJobsCalcTasksAndUsage() throws Exception {
        stubAllAvailable();
        auditLogService.record(1L, 1L, "flight_plan.calculated", "flight_plan", "fp_1", "SUCCESS", Map.of());

        mockMvc.perform(get("/api/v1/monitor/overview").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.calc24h.succeeded").value(2))
                .andExpect(jsonPath("$.data.calc24h.failed").value(1))
                .andExpect(jsonPath("$.data.calc24h.p95DurationMs").value(420))
                .andExpect(jsonPath("$.data.calcThisMonth.succeeded").value(2))
                .andExpect(jsonPath("$.data.usage.calcQuotaThisMonth").value(200))
                .andExpect(jsonPath("$.data.usage.utilizationPct").value(0.0))
                .andExpect(jsonPath("$.data.usage.tenantsActive").value(2))
                .andExpect(jsonPath("$.data.usage.usersActive").value(4))
                .andExpect(jsonPath("$.data.services.length()").value(5))
                .andExpect(jsonPath("$.data.activeCycle.airacCode").value("DEMO-2614"))
                .andExpect(jsonPath("$.data.degradedSections.length()").value(0));

        mockMvc.perform(get("/api/v1/monitor/services").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(5))
                .andExpect(jsonPath("$.data.items[0].name").value("gateway-service"));

        mockMvc.perform(get("/api/v1/monitor/jobs").param("limit", "5").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].provider").value("MOCK"))
                .andExpect(jsonPath("$.data.degraded").value(false));
        mockMvc.perform(get("/api/v1/monitor/jobs").param("limit", "0").with(monitorJwt()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/monitor/calc-tasks").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queued").value(3))
                .andExpect(jsonPath("$.data.running").value(1))
                .andExpect(jsonPath("$.data.succeeded").value(2))
                .andExpect(jsonPath("$.data.failed").value(1))
                .andExpect(jsonPath("$.data.failures.length()").value(1))
                .andExpect(jsonPath("$.data.failures[0].planNo").value("FP-1"))
                .andExpect(jsonPath("$.data.failures[0].errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.degraded").value(false));
        mockMvc.perform(get("/api/v1/monitor/calc-tasks")
                        .param("from", FIXED.toString())
                        .param("to", FIXED.toString())
                        .with(monitorJwt()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/monitor/api-usage").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.groupBy").value("TENANT"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].key").value("tn_1"))
                .andExpect(jsonPath("$.data.items[0].label").value("云途航空"))
                .andExpect(jsonPath("$.data.items[0].count").value(1));
        mockMvc.perform(get("/api/v1/monitor/api-usage").param("groupBy", "DAY").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.groupBy").value("DAY"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].count").value(1));
        mockMvc.perform(get("/api/v1/monitor/api-usage").param("groupBy", "WEEK").with(monitorJwt()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void calcTasksDegradesWhenFlightplanUnavailable() throws Exception {
        lenient().when(opsClient.fetchCalcStats(any(), any()))
                .thenReturn(CalcStatsData.unavailable(FIXED.minusHours(24), FIXED));

        mockMvc.perform(get("/api/v1/monitor/calc-tasks").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queued").value(0))
                .andExpect(jsonPath("$.data.running").value(0))
                .andExpect(jsonPath("$.data.succeeded").value(0))
                .andExpect(jsonPath("$.data.failed").value(0))
                .andExpect(jsonPath("$.data.failures.length()").value(0))
                .andExpect(jsonPath("$.data.degraded").value(true));
    }

    @Test
    void jobsDegradeWhenAeroInfoUnavailable() throws Exception {
        lenient().when(opsClient.fetchSyncRuns(anyInt())).thenReturn(SyncRunsData.unavailable());

        mockMvc.perform(get("/api/v1/monitor/jobs").with(monitorJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.degraded").value(true));
    }
}
