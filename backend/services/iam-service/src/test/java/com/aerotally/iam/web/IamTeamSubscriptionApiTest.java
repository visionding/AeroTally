package com.aerotally.iam.web;

import com.aerotally.iam.client.TenantPlanStatsClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamTeamSubscriptionApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private TenantPlanStatsClient planStatsClient;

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

    private static RequestPostProcessor platformAdminJwt(List<String> permissions) {
        return jwt().jwt(j -> j.subject("1")
                        .claim("roles", List.of("PLATFORM_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", true))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private long membershipIdOf(String email) {
        Long id = jdbcTemplate.queryForObject("""
                SELECT m.id FROM tenant_member m
                JOIN user_account u ON u.id = m.user_id
                WHERE u.email = ? AND m.tenant_id = 1
                """, Long.class, email);
        return id == null ? -1 : id;
    }

    @Test
    void platformRolesListPermissionsAndRejectInvalidScope() throws Exception {
        List<String> platformPermissions = List.of("tenant:manage");
        RequestPostProcessor platformCaller = platformAdminJwt(platformPermissions);

        mockMvc.perform(get("/api/v1/roles").param("scope", "platform").with(platformCaller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].code").value("PLATFORM_ADMIN"))
                .andExpect(jsonPath("$.data.items[0].name").value("平台管理员"))
                .andExpect(jsonPath("$.data.items[0].scope").value("PLATFORM"))
                .andExpect(jsonPath("$.data.items[0].permissions", hasSize(6)))
                .andExpect(jsonPath("$.data.items[0].permissions", hasItems(
                        "audit:read", "monitor:read", "navdata:read", "navdata:write",
                        "setting:manage", "tenant:manage")));

        mockMvc.perform(get("/api/v1/roles").param("scope", "invalid").with(platformCaller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("scope"));

        mockMvc.perform(get("/api/v1/roles").param("scope", "platform"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void platformRolesRequirePlatformAdminAndTenantRolesStayReadable() throws Exception {
        List<String> tenantManage = List.of("tenant:manage");
        mockMvc.perform(get("/api/v1/roles").param("scope", "platform")
                        .with(tenantJwt(2, 1, tenantManage)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/api/v1/roles").param("scope", "platform")
                        .with(tenantJwt(4, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/api/v1/roles").param("scope", "tenant")
                        .with(tenantJwt(4, 1, List.of("flightplan:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)));
    }

    @Test
    void rolesAndTeamMemberLifecycleProtectSelfAndLastAdmin() throws Exception {
        List<String> manage = List.of("team:read", "team:manage");

        mockMvc.perform(get("/api/v1/roles").param("scope", "tenant")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[?(@.code == 'TENANT_ADMIN')].permissions",
                        hasItem(hasItem("team:manage"))));

        mockMvc.perform(get("/api/v1/team/members").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(4)))
                .andExpect(jsonPath("$.data.items[0].id").value("tm_1"))
                .andExpect(jsonPath("$.data.items[0].userId").value("usr_2"))
                .andExpect(jsonPath("$.data.items[0].email").value("admin@demo.aero"))
                .andExpect(jsonPath("$.data.items[0].roleCode").value("TENANT_ADMIN"))
                .andExpect(jsonPath("$.data.items[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.items[0].joinedAt").exists());

        mockMvc.perform(get("/api/v1/team/members")
                        .with(tenantJwt(4, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        MvcResult created = mockMvc.perform(post("/api/v1/team/members")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"New.Person@Demo.Aero","displayName":"新同事","roleCode":"DISPATCHER"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.member.email").value("new.person@demo.aero"))
                .andExpect(jsonPath("$.data.member.roleCode").value("DISPATCHER"))
                .andExpect(jsonPath("$.data.member.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.member.id", containsString("tm_")))
                .andReturn();
        JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
        String initialPassword = createdJson.path("data").path("initialPassword").asText();
        assertThat(initialPassword).hasSize(12)
                .matches(".*[A-Z].*").matches(".*[a-z].*").matches(".*[0-9].*").matches(".*[!@#$%^&*].*");
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM user_account WHERE email = 'new.person@demo.aero'", String.class);
        assertThat(storedHash).isNotEqualTo(initialPassword);
        assertThat(passwordEncoder.matches(initialPassword, storedHash)).isTrue();

        mockMvc.perform(post("/api/v1/team/members")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"new.person@demo.aero","displayName":"重复","roleCode":"VIEWER"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        long viewerMembershipId = membershipIdOf("viewer@demo.aero");
        Long viewerUserId = jdbcTemplate.queryForObject(
                "SELECT id FROM user_account WHERE email = 'viewer@demo.aero'", Long.class);
        Integer versionBefore = jdbcTemplate.queryForObject(
                "SELECT token_version FROM user_account WHERE id = ?", Integer.class, viewerUserId);

        mockMvc.perform(patch("/api/v1/team/members/tm_" + viewerMembershipId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));

        Integer versionAfter = jdbcTemplate.queryForObject(
                "SELECT token_version FROM user_account WHERE id = ?", Integer.class, viewerUserId);
        assertThat(versionAfter).isEqualTo(versionBefore + 1);

        long adminMembershipId = membershipIdOf("admin@demo.aero");
        mockMvc.perform(patch("/api/v1/team/members/tm_" + adminMembershipId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // A caller who is not the target admin cannot remove the tenant's only active TENANT_ADMIN.
        mockMvc.perform(patch("/api/v1/team/members/tm_" + adminMembershipId)
                        .with(tenantJwt(99, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleCode":"DISPATCHER"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_TENANT_ADMIN"));

        mockMvc.perform(patch("/api/v1/team/members/tm_999999")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roleCode":"VIEWER"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(patch("/api/v1/team/members/tm_" + viewerMembershipId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void subscriptionAndUsageExposeQuotaAndLedger() throws Exception {
        List<String> read = List.of("subscription:read");
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = 12, status = 'ACTIVE' WHERE tenant_id = 1");
        jdbcTemplate.update("DELETE FROM quota_consume_idempotency WHERE tenant_id = 1");
        jdbcTemplate.update("""
                INSERT INTO quota_consume_idempotency
                    (tenant_id, idempotency_key, units, used_after, quota_after, created_at, operation, request_hash, refunded)
                VALUES (1, 'usage-a', 1, 11, 100, CURRENT_TIMESTAMP, 'CREATE', ?, FALSE)
                """, "a".repeat(64));
        jdbcTemplate.update("""
                INSERT INTO quota_consume_idempotency
                    (tenant_id, idempotency_key, units, used_after, quota_after, created_at, operation, request_hash, refunded)
                VALUES (1, 'usage-b', 1, 12, 100, CURRENT_TIMESTAMP, 'RECALCULATE', ?, TRUE)
                """, "b".repeat(64));

        mockMvc.perform(get("/api/v1/subscription").with(tenantJwt(2, 1, read)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("starter"))
                .andExpect(jsonPath("$.data.planName").value("入门版"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(100))
                .andExpect(jsonPath("$.data.calcUsed").value(12))
                .andExpect(jsonPath("$.data.remaining").value(88))
                .andExpect(jsonPath("$.data.startsAt").exists())
                .andExpect(jsonPath("$.data.features.fleet").value(true));

        mockMvc.perform(get("/api/v1/subscription/usage")
                        .with(tenantJwt(2, 1, read))
                        .param("from", LocalDate.now(ZoneOffset.UTC).minusDays(1).toString())
                        .param("to", LocalDate.now(ZoneOffset.UTC).plusDays(1).toString())
                        .param("page", "1")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[*].status", hasItem("SUCCEEDED")))
                .andExpect(jsonPath("$.data.items[*].status", hasItem("REFUNDED")))
                .andExpect(jsonPath("$.data.items[*].target", hasItem("usage-a")))
                .andExpect(jsonPath("$.data.items[*].action", hasItem("RECALCULATE")));

        mockMvc.perform(get("/api/v1/subscription/usage")
                        .with(tenantJwt(2, 1, read))
                        .param("from", "2026-12-10")
                        .param("to", "2026-12-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/subscription")
                        .with(tenantJwt(3, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void workspaceSummaryAggregatesUsageCountsRecentPlansAndNotices() throws Exception {
        when(planStatsClient.fetch("tn_1")).thenReturn(new TenantPlanStatsClient.PlanStats(
                2, 3, List.of(new TenantPlanStatsClient.RecentPlan(
                "fp_9", "FP-20261224-XYZ", "ZSPD", "ZBAA",
                OffsetDateTime.parse("2026-12-24T08:00:00Z"), "CALCULATED",
                OffsetDateTime.parse("2026-12-24T01:00:00Z"))), true));
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = 85, status = 'ACTIVE' WHERE tenant_id = 1");

        mockMvc.perform(get("/api/v1/workspace/summary")
                        .with(tenantJwt(4, 1, List.of("flightplan:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usage.calcUsed").value(85))
                .andExpect(jsonPath("$.data.usage.calcQuota").value(100))
                .andExpect(jsonPath("$.data.usage.remaining").value(15))
                .andExpect(jsonPath("$.data.usage.period").exists())
                .andExpect(jsonPath("$.data.counts.draft").value(2))
                .andExpect(jsonPath("$.data.counts.calculated").value(3))
                .andExpect(jsonPath("$.data.recentPlans[0].planNo").value("FP-20261224-XYZ"))
                .andExpect(jsonPath("$.data.recentPlans[0].origin").value("ZSPD"))
                .andExpect(jsonPath("$.data.recentPlans[0].status").value("CALCULATED"))
                .andExpect(jsonPath("$.data.notices", hasItem(containsString("85%"))));

    }

    @Test
    void workspaceSummaryNotesExhaustedQuota() throws Exception {
        when(planStatsClient.fetch("tn_1")).thenReturn(new TenantPlanStatsClient.PlanStats(0, 0, List.of(), true));
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = 100, status = 'ACTIVE' WHERE tenant_id = 1");

        mockMvc.perform(get("/api/v1/workspace/summary")
                        .with(tenantJwt(4, 1, List.of("flightplan:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usage.remaining").value(0))
                .andExpect(jsonPath("$.data.notices", hasItem(containsString("已用尽"))));
    }
}
