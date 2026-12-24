package com.aerotally.iam.web;

import com.aerotally.iam.messaging.AuditEventHandler;
import com.aerotally.iam.service.AuditLogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamAuditApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private AuditEventHandler auditEventHandler;

    private static RequestPostProcessor platformJwt(List<String> permissions) {
        return jwt().jwt(j -> j.subject("1")
                        .claim("roles", List.of("PLATFORM_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", true))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private static RequestPostProcessor tenantJwt(long userId, long tenantId, List<String> permissions) {
        return jwt().jwt(j -> j.subject(String.valueOf(userId))
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "north")
                        .claim("roles", List.of("TENANT_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    @BeforeEach
    void clearAuditLog() {
        jdbcTemplate.update("DELETE FROM audit_log");
    }

    @Test
    void auditEventHandlerPersistsOutboxEventIdempotently() {
        String message = """
                {"eventId":"evt-audit-1","event":"at-audit-event","occurredAt":"2026-12-24T01:02:03Z",
                 "tenantId":"tn_1","actorId":"usr_2",
                 "data":{"action":"flightplan.calculated","resourceType":"flight_plan","resourceId":"fp_1",
                         "result":"SUCCESS","detail":{"planNo":"AT-20261224-0001","version":1},"traceId":"trace-1"}}
                """;

        assertThat(auditEventHandler.handle(message)).isTrue();
        assertThat(auditEventHandler.handle(message)).isFalse();
        assertThat(auditEventHandler.handle("not-json")).isFalse();
        assertThat(auditEventHandler.handle("{\"event\":\"at-audit-event\",\"data\":{}}")).isFalse();

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE event_id = 'evt-audit-1'", Integer.class);
        assertThat(count).isEqualTo(1);
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT tenant_id, actor_id, action, resource_type, resource_id, result, trace_id, "
                        + "CAST(detail AS VARCHAR) AS detail FROM audit_log WHERE event_id = 'evt-audit-1'");
        assertThat(((Number) row.get("tenant_id")).longValue()).isEqualTo(1L);
        assertThat(((Number) row.get("actor_id")).longValue()).isEqualTo(2L);
        assertThat(row.get("action")).isEqualTo("flightplan.calculated");
        assertThat(row.get("resource_type")).isEqualTo("flight_plan");
        assertThat(row.get("resource_id")).isEqualTo("fp_1");
        assertThat(row.get("result")).isEqualTo("SUCCESS");
        assertThat(row.get("trace_id")).isEqualTo("trace-1");
        assertThat(String.valueOf(row.get("detail"))).contains("AT-20261224-0001");
    }

    @Test
    void searchAndDetailRespectPermissionTenantScopeAndFilters() throws Exception {
        Map<String, Object> detailA = new LinkedHashMap<>();
        detailA.put("email", "alice@demo.aero");
        detailA.put("reason", "INVALID_CREDENTIALS");
        auditLogService.record(1L, 2L, "login.failure", "user", "usr_2", AuditLogService.RESULT_FAILURE, detailA);
        auditLogService.record(1L, 2L, "team.invitation.created", "team_invitation", "=cmd", AuditLogService.RESULT_SUCCESS, detailA);
        auditLogService.record(2L, 5L, "login.success", "user", "usr_5", AuditLogService.RESULT_SUCCESS, detailA);

        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(tenantJwt(2, 1, List.of("flightplan:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        // Platform admin sees all tenants and can filter by public tenant id / prefix / q.
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items[0].action").value("login.success"))
                .andExpect(jsonPath("$.data.items[0].tenantId").value("tn_2"))
                .andExpect(jsonPath("$.data.items[0].actorId").value("usr_5"))
                .andExpect(jsonPath("$.data.items[0].tenantCode").value("north"))
                .andExpect(jsonPath("$.data.items[0].detail.email").value("alice@demo.aero"));
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"tn_1\",\"actionPrefix\":\"login.\",\"q\":\"ALICE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].action").value("login.failure"))
                .andExpect(jsonPath("$.data.items[0].result").value("FAILURE"));
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actionPrefix\":\"team.invitation.\",\"actor\":\"admin@demo.aero\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].resourceId").value("=cmd"));
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2099-01-01T00:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-12-31T00:00:00Z\",\"to\":\"2026-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"page\":2,\"size\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items", hasSize(1)));

        // Tenant-scoped audit:read is forced to its own tenant and cannot request/read another tenant.
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(tenantJwt(2, 1, List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));
        mockMvc.perform(post("/api/v1/audit-logs/search")
                        .with(tenantJwt(2, 1, List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"tn_2\"}"))
                .andExpect(status().isForbidden());
        String northAuditId = jdbcTemplate.queryForObject(
                "SELECT id FROM audit_log WHERE tenant_id = 2", Long.class).toString();
        mockMvc.perform(get("/api/v1/audit-logs/aud_" + northAuditId)
                        .with(tenantJwt(2, 1, List.of("audit:read"))))
                .andExpect(status().isNotFound());
        String demoAuditId = jdbcTemplate.queryForObject(
                "SELECT id FROM audit_log WHERE tenant_id = 1 AND action = 'login.failure'", Long.class).toString();
        mockMvc.perform(get("/api/v1/audit-logs/aud_" + demoAuditId)
                        .with(platformJwt(List.of("audit:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("aud_" + demoAuditId))
                .andExpect(jsonPath("$.data.action").value("login.failure"))
                .andExpect(jsonPath("$.data.detail.reason").value("INVALID_CREDENTIALS"));
        mockMvc.perform(get("/api/v1/audit-logs/bad_1")
                        .with(platformJwt(List.of("audit:read"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void exportReturnsCsvWithFormulaInjectionProtectionAndLoginWritesAudit() throws Exception {
        auditLogService.record(1L, 2L, "team.invitation.created", "team_invitation", "=cmd",
                AuditLogService.RESULT_SUCCESS, Map.of("email", "alice@demo.aero", "note", "a,b\"c"));
        auditLogService.record(1L, null, "login.failure", "user", null,
                AuditLogService.RESULT_FAILURE, Map.of("reason", "INVALID_CREDENTIALS"));

        MvcResult result = mockMvc.perform(post("/api/v1/audit-logs/export")
                        .with(platformJwt(List.of("audit:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actionPrefix\":\"team.invitation.\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string("Content-Disposition",
                        containsString("attachment; filename=\"audit-logs-")))
                .andReturn();
        String csv = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿时间(UTC)");
        assertThat(csv).contains("team.invitation.created");
        assertThat(csv).contains("'=cmd");
        assertThat(csv).contains("\"\"email\"\":\"\"alice@demo.aero\"\"");
        assertThat(csv).contains("\"\"note\"\":\"\"a,b");
        assertThat(csv).doesNotContain("login.failure");

        mockMvc.perform(post("/api/v1/audit-logs/export")
                        .with(tenantJwt(2, 1, List.of("flightplan:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // Real login writes login.success audit in the same request.
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@demo.aero","password":"Demo@1234","tenantCode":"demo"}
                                """))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'login.success' AND tenant_id = 1 AND actor_id = 2",
                Integer.class)).isEqualTo(1);
        JsonNode detail = objectMapper.readTree(jdbcTemplate.queryForObject(
                "SELECT CAST(detail AS VARCHAR) FROM audit_log WHERE action = 'login.success'", String.class));
        assertThat(detail.path("email").asText()).isEqualTo("admin@demo.aero");
        assertThat(detail.path("tenantCode").asText()).isEqualTo("demo");
        assertThat(detail.has("password")).isFalse();
    }
}
