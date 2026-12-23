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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetQuota() {
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = 0");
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

    private static String body(String tenantId, String key) {
        return """
                {"tenantId":"%s","units":1,"idempotencyKey":"%s"}
                """.formatted(tenantId, key);
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("tn_1", "key-unauth")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void consumeIsSynchronousAndIdempotentPerTenant() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("tn_1", "key-1")))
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
                        .content(body("tn_1", "key-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.used").value(1))
                .andExpect(jsonPath("$.data.remaining").value(99));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("tn_1", "key-2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.used").value(2))
                .andExpect(jsonPath("$.data.remaining").value(98));
    }

    @Test
    void crossTenantQuotaConsumeIsForbidden() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("tn_2", "key-cross")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void exhaustedQuotaReturns429AndDoesNotIncrement() throws Exception {
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = (SELECT calc_quota FROM subscription_plan WHERE code = 'starter') WHERE tenant_id = 1");

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("tn_1", "key-exceeded")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        Integer used = jdbcTemplate.queryForObject(
                "SELECT used_calc_count FROM tenant_subscription WHERE tenant_id = 1", Integer.class);
        org.assertj.core.api.Assertions.assertThat(used).isEqualTo(100);
    }

    @Test
    void invalidTenantIdAndUnitsAreRejected() throws Exception {
        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("bad", "key-bad")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/internal/v1/quota/try-consume")
                        .with(tenantJwt(1L, List.of("flightplan:create")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"tn_1\",\"units\":2,\"idempotencyKey\":\"key-units\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
