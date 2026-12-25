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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamAdminApiTest {

    private static final List<String> PLATFORM_PERMISSIONS = List.of(
            "tenant:manage", "audit:read", "subscription:read", "navdata:read", "navdata:write");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TenantPlanStatsClient planStatsClient;

    private static RequestPostProcessor platformJwt() {
        return platformJwt(1L);
    }

    private static RequestPostProcessor platformJwt(long userId) {
        return jwt().jwt(j -> j.subject(String.valueOf(userId))
                        .claim("roles", List.of("PLATFORM_ADMIN"))
                        .claim("permissions", PLATFORM_PERMISSIONS)
                        .claim("isPlatformAdmin", true))
                .authorities(PLATFORM_PERMISSIONS.stream()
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

    @Test
    void tenantListSupportsFiltersPagingAndRequiresTenantManage() throws Exception {
        mockMvc.perform(get("/api/v1/tenants"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/tenants")
                        .with(tenantJwt(2, 1, List.of("subscription:read", "team:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/tenants").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].id", matchesPattern("^tn_[0-9]+$")))
                .andExpect(jsonPath("$.data.items[?(@.code == 'demo')].name", hasItem("云途航空")))
                .andExpect(jsonPath("$.data.items[?(@.code == 'demo')].planCode", hasItem("starter")))
                .andExpect(jsonPath("$.data.items[?(@.code == 'demo')].calcQuotaMonthly", hasItem(100)))
                .andExpect(jsonPath("$.data.items[?(@.code == 'demo')].memberCount", hasItem(4)))
                .andExpect(jsonPath("$.data.items[?(@.code == 'north')].memberCount", hasItem(1)));

        mockMvc.perform(get("/api/v1/tenants").param("q", "云途").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].code").value("demo"));
        mockMvc.perform(get("/api/v1/tenants").param("status", "ACTIVE")
                        .param("planCode", "starter").param("page", "2").param("size", "1")
                        .with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.total").value(2));
        mockMvc.perform(get("/api/v1/tenants").param("status", "DELETED").with(platformJwt()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        String demoId = tenantIdByCode("demo");
        mockMvc.perform(get("/api/v1/tenants/" + demoId).with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("demo"))
                .andExpect(jsonPath("$.data.planName").value("入门版"))
                .andExpect(jsonPath("$.data.calcUsed").value(0))
                .andExpect(jsonPath("$.data.remaining").value(100))
                .andExpect(jsonPath("$.data.createdAt").exists());
        mockMvc.perform(get("/api/v1/tenants/tn_99999").with(platformJwt()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get("/api/v1/tenants/bad-id").with(platformJwt()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTenantProvisionsSubscriptionAndTenantAdminAtomically() throws Exception {
        String payload = """
                {
                  "code": "skyline",
                  "name": "天际航空",
                  "planCode": "pro",
                  "adminEmail": "admin@skyline.aero",
                  "adminDisplayName": "陈管理"
                }
                """;
        MvcResult created = mockMvc.perform(post("/api/v1/tenants")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tenant.id", matchesPattern("^tn_[0-9]+$")))
                .andExpect(jsonPath("$.data.tenant.code").value("skyline"))
                .andExpect(jsonPath("$.data.tenant.name").value("天际航空"))
                .andExpect(jsonPath("$.data.tenant.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.tenant.planCode").value("pro"))
                .andExpect(jsonPath("$.data.tenant.calcQuotaMonthly").value(1000))
                .andExpect(jsonPath("$.data.tenant.memberCount").value(1))
                .andExpect(jsonPath("$.data.initialPassword").isString())
                .andExpect(jsonPath("$.data.initialPassword", matchesPattern("^.{12}$")))
                .andReturn();
        JsonNode data = objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
        String tenantId = data.path("tenant").path("id").asText();
        String initialPassword = data.path("initialPassword").asText();
        assertThat(initialPassword).doesNotContain(" ");

        Integer users = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_account WHERE email = 'admin@skyline.aero' AND is_platform_admin = FALSE",
                Integer.class);
        assertThat(users).isEqualTo(1);
        Integer members = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM tenant_member tm
                JOIN tenant t ON t.id = tm.tenant_id
                JOIN user_account u ON u.id = tm.user_id
                JOIN role r ON r.id = tm.role_id
                WHERE t.code = 'skyline' AND u.email = 'admin@skyline.aero' AND r.code = 'TENANT_ADMIN'
                """, Integer.class);
        assertThat(members).isEqualTo(1);
        Integer auditRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'tenant.created' AND resource_id = ?",
                Integer.class, tenantId);
        assertThat(auditRows).isEqualTo(1);
        String auditDetail = jdbcTemplate.queryForObject(
                "SELECT CAST(detail AS VARCHAR) FROM audit_log WHERE action = 'tenant.created'",
                String.class);
        assertThat(auditDetail).doesNotContain(initialPassword);

        mockMvc.perform(post("/api/v1/tenants")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mockMvc.perform(post("/api/v1/tenants")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"skyline","name":"重复代码","planCode":"starter",
                                 "adminEmail":"another@skyline.aero","adminDisplayName":"管理员"}
                                """))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/tenants")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"skyline2","name":"重复邮箱","planCode":"starter",
                                 "adminEmail":"admin@skyline.aero","adminDisplayName":"管理员"}
                                """))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/tenants")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"skyline3","name":"缺少套餐","planCode":"missing",
                                 "adminEmail":"admin@skyline3.aero","adminDisplayName":"管理员"}
                                """))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/tenants")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"BAD CODE","name":"","planCode":"pro",
                                 "adminEmail":"not-an-email","adminDisplayName":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void updateTenantSuspendsRevokesRefreshTokensAndUpdatesName() throws Exception {
        String demoId = tenantIdByCode("demo");
        jdbcTemplate.update("""
                INSERT INTO refresh_token (user_id, tenant_id, token_hash, family_id, expires_at)
                VALUES (2, 1, 'hash-admin-console-test', 'family-admin-console', CURRENT_TIMESTAMP)
                """);

        mockMvc.perform(patch("/api/v1/tenants/" + demoId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"name\":\"云途航空（暂停）\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.data.name").value("云途航空（暂停）"));
        Integer activeTokens = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE family_id = 'family-admin-console' AND revoked_at IS NULL",
                Integer.class);
        assertThat(activeTokens).isZero();
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'tenant.updated' AND tenant_id = 1", Integer.class);
        assertThat(audits).isEqualTo(1);

        mockMvc.perform(patch("/api/v1/tenants/" + demoId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.name").value("云途航空（暂停）"));

        mockMvc.perform(patch("/api/v1/tenants/" + demoId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELETED\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/tenants/" + demoId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/tenants/" + demoId)
                        .with(tenantJwt(2, 1, List.of("subscription:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void updateTenantSubscriptionSupportsQuotaOverrideAndPreservesEndsAt() throws Exception {
        String demoId = tenantIdByCode("demo");
        mockMvc.perform(put("/api/v1/tenants/" + demoId + "/subscription")
                        .with(tenantJwt(2, 1, List.of("subscription:read", "subscription:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"pro\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/tenants/" + demoId + "/subscription")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"pro\",\"quotaOverride\":1234,"
                                + "\"endsAt\":\"2027-01-31T23:59:59Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("pro"))
                .andExpect(jsonPath("$.data.planName").value("专业版"))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(1234))
                .andExpect(jsonPath("$.data.remaining").value(1234))
                .andExpect(jsonPath("$.data.endsAt").exists());

        mockMvc.perform(get("/api/v1/subscription")
                        .with(tenantJwt(2, 1, List.of("subscription:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("pro"))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(1234))
                .andExpect(jsonPath("$.data.endsAt").value("2027-01-31T23:59:59Z"));
        mockMvc.perform(get("/api/v1/tenants/" + demoId).with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.quotaOverride").value(1234))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(1234));

        mockMvc.perform(put("/api/v1/tenants/" + demoId + "/subscription")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"enterprise\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("enterprise"))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(10000))
                .andExpect(jsonPath("$.data.endsAt").value("2027-01-31T23:59:59Z"));
        mockMvc.perform(get("/api/v1/tenants/" + demoId).with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.quotaOverride").doesNotExist())
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(10000));

        mockMvc.perform(put("/api/v1/tenants/" + demoId + "/subscription")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"pro\",\"quotaOverride\":-1}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/tenants/" + demoId + "/subscription")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"missing\"}"))
                .andExpect(status().isNotFound());
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'tenant.subscription.updated'",
                Integer.class);
        assertThat(audits).isEqualTo(2);
    }

    @Test
    void tenantMembersListIsAdminScoped() throws Exception {
        String demoId = tenantIdByCode("demo");
        mockMvc.perform(get("/api/v1/tenants/" + demoId + "/members").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(4)))
                .andExpect(jsonPath("$.data.items[?(@.email == 'admin@demo.aero')].roleCode",
                        hasItem("TENANT_ADMIN")))
                .andExpect(jsonPath("$.data.items[0].id", matchesPattern("^tm_[0-9]+$")))
                .andExpect(jsonPath("$.data.items[0].userId", matchesPattern("^usr_[0-9]+$")));
        mockMvc.perform(get("/api/v1/tenants/" + demoId + "/members")
                        .with(tenantJwt(2, 1, List.of("team:read"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void platformUsersListCreateUpdateAndProtectSelfDisable() throws Exception {
        mockMvc.perform(get("/api/v1/users")
                        .with(tenantJwt(2, 1, List.of("team:manage"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/users").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value("usr_1"))
                .andExpect(jsonPath("$.data.items[0].email").value("admin@aerotally.dev"))
                .andExpect(jsonPath("$.data.items[0].roles", hasItem("PLATFORM_ADMIN")));

        MvcResult created = mockMvc.perform(post("/api/v1/users")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"Ops@AeroTally.dev\",\"displayName\":\"运维二号\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.id", matchesPattern("^usr_[0-9]+$")))
                .andExpect(jsonPath("$.data.user.email").value("ops@aerotally.dev"))
                .andExpect(jsonPath("$.data.user.displayName").value("运维二号"))
                .andExpect(jsonPath("$.data.user.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.user.createdAt").exists())
                .andExpect(jsonPath("$.data.initialPassword", matchesPattern("^.{12}$")))
                .andReturn();
        String newUserId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("user").path("id").asText();

        mockMvc.perform(post("/api/v1/users")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ops@aerotally.dev\",\"displayName\":\"重复\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/users")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bad\",\"displayName\":\"\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/users/" + newUserId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"运维主管\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("运维主管"));

        mockMvc.perform(get("/api/v1/users").param("q", "ops").param("status", "ACTIVE")
                        .with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].email").value("ops@aerotally.dev"));

        mockMvc.perform(patch("/api/v1/users/usr_1")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(patch("/api/v1/users/" + newUserId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
        Integer tokenVersion = jdbcTemplate.queryForObject(
                "SELECT token_version FROM user_account WHERE email = 'ops@aerotally.dev'", Integer.class);
        assertThat(tokenVersion).isEqualTo(2);
        mockMvc.perform(patch("/api/v1/users/usr_3")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isNotFound());
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'platform_user.created'", Integer.class);
        assertThat(audits).isEqualTo(1);
        Integer updatedAudits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'platform_user.updated'", Integer.class);
        assertThat(updatedAudits).isEqualTo(2);
    }

    @Test
    void platformUserPasswordResetRotatesPasswordAndRevokesSessions() throws Exception {
        mockMvc.perform(post("/api/v1/users/usr_1/reset-password")
                        .with(tenantJwt(2, 1, List.of("team:manage"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(post("/api/v1/users/usr_1/reset-password"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@aerotally.dev\",\"password\":\"Admin@1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").exists());
        Integer activeBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = 1 AND revoked_at IS NULL",
                Integer.class);
        assertThat(activeBefore).isEqualTo(1);

        MvcResult reset = mockMvc.perform(post("/api/v1/users/usr_1/reset-password")
                        .with(platformJwt(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.user.id").value("usr_1"))
                .andExpect(jsonPath("$.data.user.email").value("admin@aerotally.dev"))
                .andExpect(jsonPath("$.data.user.displayName").value("平台管理员"))
                .andExpect(jsonPath("$.data.user.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.initialPassword", matchesPattern("^.{12}$")))
                .andReturn();
        String newPassword = objectMapper.readTree(reset.getResponse().getContentAsString())
                .path("data").path("initialPassword").asText();
        assertThat(newPassword).isNotEqualTo("Admin@1234");

        Integer tokenVersion = jdbcTemplate.queryForObject(
                "SELECT token_version FROM user_account WHERE id = 1", Integer.class);
        assertThat(tokenVersion).isEqualTo(2);
        Integer activeAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE user_id = 1 AND revoked_at IS NULL",
                Integer.class);
        assertThat(activeAfter).isZero();
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'platform_user.password_reset'",
                Integer.class);
        assertThat(audits).isEqualTo(1);
        String auditDetail = jdbcTemplate.queryForObject(
                "SELECT CAST(detail AS VARCHAR) FROM audit_log "
                        + "WHERE action = 'platform_user.password_reset'", String.class);
        assertThat(auditDetail).doesNotContain(newPassword).doesNotContain("password");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@aerotally.dev\",\"password\":\"Admin@1234\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("email", "admin@aerotally.dev", "password", newPassword))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").exists());

        mockMvc.perform(post("/api/v1/users/bad-id/reset-password")
                        .with(platformJwt(1L)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/users/usr_2/reset-password")
                        .with(platformJwt(1L)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/users/usr_99999/reset-password")
                        .with(platformJwt(1L)))
                .andExpect(status().isNotFound());
    }

    @Test
    void subscriptionPlansAdminCrudAndCatalogVisibility() throws Exception {
        mockMvc.perform(get("/api/v1/subscription-plans").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[0].id", matchesPattern("^pl_[0-9]+$")));

        MvcResult created = mockMvc.perform(post("/api/v1/subscription-plans")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"team","name":"团队版","description":"小团队套餐",
                                 "priceCents":49900,"calcQuotaMonthly":2500,
                                 "features":{"fleet":true,"webhooks":true},"status":"ACTIVE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id", matchesPattern("^pl_[0-9]+$")))
                .andExpect(jsonPath("$.data.code").value("team"))
                .andExpect(jsonPath("$.data.name").value("团队版"))
                .andExpect(jsonPath("$.data.description").value("小团队套餐"))
                .andExpect(jsonPath("$.data.priceCents").value(49900))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(2500))
                .andExpect(jsonPath("$.data.features.webhooks").value(true))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        String planId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(post("/api/v1/subscription-plans")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"team","name":"重复","priceCents":1,"calcQuotaMonthly":1,"status":"ACTIVE"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mockMvc.perform(post("/api/v1/subscription-plans")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"BAD CODE","name":"","priceCents":-1,"calcQuotaMonthly":0,"status":"ACTIVE"}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/subscription-plans")
                        .with(tenantJwt(2, 1, List.of("subscription:read", "subscription:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"oops","name":"越权","priceCents":0,"calcQuotaMonthly":1,"status":"ACTIVE"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/subscription-plans/" + planId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"priceCents":59900,"calcQuotaMonthly":3000,
                                 "features":{"fleet":true,"auditLog":true},"status":"INACTIVE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(planId))
                .andExpect(jsonPath("$.data.code").value("team"))
                .andExpect(jsonPath("$.data.description").value("小团队套餐"))
                .andExpect(jsonPath("$.data.priceCents").value(59900))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(3000))
                .andExpect(jsonPath("$.data.features.auditLog").value(true))
                .andExpect(jsonPath("$.data.features.webhooks").doesNotExist())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));

        mockMvc.perform(get("/api/v1/subscription-plans").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(4)))
                .andExpect(jsonPath("$.data.items[?(@.code == 'team')].status", hasItem("INACTIVE")));
        mockMvc.perform(get("/api/v1/subscription-plans")
                        .with(tenantJwt(2, 1, List.of("subscription:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[?(@.code == 'team')]", hasSize(0)));

        mockMvc.perform(patch("/api/v1/subscription-plans/pl_99999")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priceCents\":100}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/v1/subscription-plans/" + planId)
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priceCents\":-5}"))
                .andExpect(status().isBadRequest());
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action LIKE 'subscription_plan.%'", Integer.class);
        assertThat(audits).isEqualTo(2);
    }

    @Test
    void subscriptionRecordsListSupportsFiltersAndPermissions() throws Exception {
        mockMvc.perform(get("/api/v1/subscriptions"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/subscriptions")
                        .with(tenantJwt(2, 1, List.of("subscription:read"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/subscriptions").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].tenantId", matchesPattern("^tn_[0-9]+$")))
                .andExpect(jsonPath("$.data.items[?(@.tenantCode == 'demo')].tenantName", hasItem("云途航空")))
                .andExpect(jsonPath("$.data.items[?(@.tenantCode == 'demo')].planCode", hasItem("starter")))
                .andExpect(jsonPath("$.data.items[?(@.tenantCode == 'demo')].status", hasItem("ACTIVE")));

        String demoId = tenantIdByCode("demo");
        mockMvc.perform(get("/api/v1/subscriptions").param("tenantId", demoId)
                        .param("status", "ACTIVE").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].tenantCode").value("demo"));
        mockMvc.perform(get("/api/v1/subscriptions").param("status", "EXPIRED").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));
        mockMvc.perform(get("/api/v1/subscriptions").param("status", "PAUSED").with(platformJwt()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/subscriptions").param("tenantId", "bad").with(platformJwt()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/subscriptions").param("tenantId", "tn_99999").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));
    }

    private String tenantIdByCode(String code) {
        Long id = jdbcTemplate.queryForObject("SELECT id FROM tenant WHERE code = ?", Long.class, code);
        return "tn_" + id;
    }
}
