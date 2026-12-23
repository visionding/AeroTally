package com.aerotally.iam.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
class IamQuotaApiTest {

    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetQuota() {
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = 0, status = 'ACTIVE'");
        jdbcTemplate.update("DELETE FROM quota_consume_idempotency");
    }

    private static RequestPostProcessor tenantJwt(long tenantId, List<String> permissions) {
        return jwt().jwt(j -> j.subject("2")
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "north")
                        .claim("roles", List.of("DISPATCHER"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> new org.springframework.security.core.authority.SimpleGrantedAuthority(p))
                        .toArray(org.springframework.security.core.GrantedAuthority[]::new));
    }

    private static String consumeBody(String tenantId, String key, String operation, String requestHash) {
        return """
                {"tenantId":"%s","units":1,"idempotencyKey":"%s","operation":"%s","requestHash":"%s"}
                """.formatted(tenantId, key, operation, requestHash);
    }

    private static String releaseBody(String tenantId, String key, String operation, String requestHash) {
        return """
                {"tenantId":"%s","idempotencyKey":"%s","operation":"%s","requestHash":"%s"}
                """.formatted(tenantId, key, operation, requestHash);
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-unauth", "CREATE", HASH_A)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void consumeIsSynchronousAndIdempotentPerTenant() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-1", "CREATE", HASH_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.allowed").value(true))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.used").value(1))
                .andExpect(jsonPath("$.data.quota").value(100))
                .andExpect(jsonPath("$.data.remaining").value(99));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-1", "CREATE", HASH_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.used").value(1))
                .andExpect(jsonPath("$.data.remaining").value(99));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-2", "CREATE", HASH_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.used").value(2))
                .andExpect(jsonPath("$.data.remaining").value(98));
    }

    @Test
    void reusingKeyWithDifferentOperationOrHashIsRejected() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-bound", "CREATE", HASH_A)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-bound", "CREATE", HASH_B)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-bound", "RECALCULATE", HASH_A)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        Integer used = jdbcTemplate.queryForObject(
                "SELECT used_calc_count FROM tenant_subscription WHERE tenant_id = 1", Integer.class);
        org.assertj.core.api.Assertions.assertThat(used).isEqualTo(1);
    }

    @Test
    void replayRequiresActiveSubscription() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-active", "CREATE", HASH_A)))
                .andExpect(status().isOk());

        jdbcTemplate.update("UPDATE tenant_subscription SET status = 'SUSPENDED' WHERE tenant_id = 1");

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-active", "CREATE", HASH_A)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("QUOTA_UNAVAILABLE"));
    }

    @Test
    void releaseRollsBackQuotaOnceAndBlocksReplayOfRefundedKey() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-release", "CREATE", HASH_A)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/internal/v1/quota/release")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(releaseBody("tn_1", "key-release", "CREATE", HASH_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.released").value(true))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.used").value(0))
                .andExpect(jsonPath("$.data.remaining").value(100));

        mockMvc.perform(post("/internal/v1/quota/release")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(releaseBody("tn_1", "key-release", "CREATE", HASH_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.released").value(false))
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.used").value(0));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-release", "CREATE", HASH_A)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        Integer used = jdbcTemplate.queryForObject(
                "SELECT used_calc_count FROM tenant_subscription WHERE tenant_id = 1", Integer.class);
        org.assertj.core.api.Assertions.assertThat(used).isZero();
    }

    @Test
    void releaseWithDifferentBindingIsRejected() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-release-bind", "CREATE", HASH_A)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/internal/v1/quota/release")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(releaseBody("tn_1", "key-release-bind", "CREATE", HASH_B)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        Integer used = jdbcTemplate.queryForObject(
                "SELECT used_calc_count FROM tenant_subscription WHERE tenant_id = 1", Integer.class);
        org.assertj.core.api.Assertions.assertThat(used).isEqualTo(1);
    }

    @Test
    void crossTenantQuotaConsumeIsForbidden() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_2", "key-cross", "CREATE", HASH_A)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void exhaustedQuotaReturns429AndDoesNotIncrement() throws Exception {
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = (SELECT calc_quota FROM subscription_plan WHERE code = 'starter') WHERE tenant_id = 1");

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-exceeded", "CREATE", HASH_A)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        Integer used = jdbcTemplate.queryForObject(
                "SELECT used_calc_count FROM tenant_subscription WHERE tenant_id = 1", Integer.class);
        org.assertj.core.api.Assertions.assertThat(used).isEqualTo(100);
    }

    @Test
    void invalidTenantIdUnitsOperationAndHashAreRejected() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("bad", "key-bad", "CREATE", HASH_A)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tenantId":"tn_1","units":2,"idempotencyKey":"key-units","operation":"CREATE","requestHash":"%s"}
                                """.formatted(HASH_A)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-op", "bad-op", HASH_A)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(consumeBody("tn_1", "key-hash", "CREATE", "not-a-hash")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
