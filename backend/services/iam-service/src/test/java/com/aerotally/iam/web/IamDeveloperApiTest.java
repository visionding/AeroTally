package com.aerotally.iam.web;

import com.aerotally.iam.service.WebhookDeliveryService;
import com.aerotally.iam.service.WebhookTransport;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamDeveloperApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private WebhookDeliveryService webhookDeliveryService;

    @MockBean
    private WebhookTransport webhookTransport;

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
    void apiKeyLifecycleHashesSecretAndExchangesForScopedToken() throws Exception {
        List<String> manage = List.of("developer:manage");

        mockMvc.perform(get("/api/v1/api-keys")
                        .with(tenantJwt(3, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/api-keys").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));

        mockMvc.perform(post("/api/v1/api-keys")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"bad-scope","scopes":["admin:all"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/v1/api-keys")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"past-expiry","scopes":["flightplan:read"],"expiresAt":"2020-01-01T00:00:00Z"}
                                """))
                .andExpect(status().isBadRequest());

        MvcResult created = mockMvc.perform(post("/api/v1/api-keys")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"签派集成","scopes":["flightplan:read","fleet:read"],"expiresAt":"2030-01-01T00:00:00Z"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.apiKey.id", containsString("ak_")))
                .andExpect(jsonPath("$.data.apiKey.name").value("签派集成"))
                .andExpect(jsonPath("$.data.apiKey.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.apiKey.scopes", hasSize(2)))
                .andExpect(jsonPath("$.data.apiKey.expiresAt").value("2030-01-01T00:00:00Z"))
                .andReturn();
        JsonNode body = objectMapper.readTree(created.getResponse().getContentAsString());
        JsonNode data = body.path("data");
        String apiKeyId = data.path("apiKey").path("id").asText();
        String prefix = data.path("apiKey").path("prefix").asText();
        String secret = data.path("secret").asText();
        assertThat(prefix).startsWith("atk_").hasSize(12);
        assertThat(secret).startsWith(prefix + "_");

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT prefix, key_hash FROM api_key WHERE id = ?",
                Long.parseLong(apiKeyId.substring("ak_".length())));
        assertThat(stored.get("key_hash")).isNotEqualTo(secret).asString().hasSize(64);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM api_key WHERE key_hash = ?",
                Integer.class, secret)).isZero();

        mockMvc.perform(get("/api/v1/api-keys").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].secret").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].prefix").value(prefix));

        mockMvc.perform(post("/internal/v1/api-keys/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("key", secret))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        MvcResult exchanged = mockMvc.perform(post("/internal/v1/api-keys/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("key", secret))))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken = objectMapper.readTree(exchanged.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
        Jwt decoded = jwtDecoder.decode(accessToken);
        assertThat(decoded.getSubject()).isEqualTo("2");
        assertThat(decoded.getClaimAsString("tenantCode")).isEqualTo("demo");
        assertThat(decoded.<List<String>>getClaim("roles")).containsExactly("API_CLIENT");
        assertThat(decoded.<List<String>>getClaim("permissions"))
                .containsExactlyInAnyOrder("flightplan:read", "fleet:read");

        mockMvc.perform(get("/api/v1/api-keys").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].lastUsedAt").exists());

        mockMvc.perform(post("/internal/v1/api-keys/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"key":"atk_00000000_invalid"}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/v1/api-keys/" + apiKeyId)
                        .with(tenantJwt(2, 2, manage)))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/api-keys/" + apiKeyId).with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/api-keys").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].status").value("REVOKED"));

        mockMvc.perform(post("/internal/v1/api-keys/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("key", secret))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/api-keys").with(tenantJwt(2, 2, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));
    }

    @Test
    void expiredApiKeyCannotBeExchanged() throws Exception {
        List<String> manage = List.of("developer:manage");
        String expiresAt = Instant.now().plusSeconds(1).toString();
        MvcResult created = mockMvc.perform(post("/api/v1/api-keys")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "short-lived",
                                "scopes", List.of("flightplan:read"),
                                "expiresAt", expiresAt))))
                .andExpect(status().isOk())
                .andReturn();
        String secret = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("secret").asText();
        Thread.sleep(1200);
        mockMvc.perform(post("/internal/v1/api-keys/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("key", secret))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/api-keys").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].status").value("EXPIRED"));
    }

    @Test
    void webhookCrudValidatesPublicUrlsAndDeliversEvents() throws Exception {
        List<String> manage = List.of("developer:manage");

        mockMvc.perform(get("/api/v1/webhooks")
                        .with(tenantJwt(3, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/webhooks")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"http://localhost:8080/hook","events":["at-plan-calculated"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/v1/webhooks")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"http://127.0.0.1/hook","events":["at-plan-calculated"]}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/webhooks")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"https://93.184.216.34/hook","events":["at-calc-finished"]}
                                """))
                .andExpect(status().isOk());

        MvcResult created = mockMvc.perform(post("/api/v1/webhooks")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"https://93.184.216.34/hooks/aerotally","events":["at-plan-calculated"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.webhook.id", containsString("wh_")))
                .andExpect(jsonPath("$.data.webhook.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.webhook.url").value("https://93.184.216.34/hooks/aerotally"))
                .andExpect(jsonPath("$.data.secret", containsString("whsec_")))
                .andReturn();
        JsonNode data = objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
        String webhookId = data.path("webhook").path("id").asText();
        String secret = data.path("secret").asText();
        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT secret_hash, events FROM webhook WHERE id = ?",
                Long.parseLong(webhookId.substring("wh_".length())));
        assertThat(stored.get("secret_hash")).isNotEqualTo(secret).asString().hasSize(64);
        assertThat(stored.get("events").toString()).contains("at-plan-calculated");

        mockMvc.perform(get("/api/v1/webhooks").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].secret").doesNotExist());

        mockMvc.perform(patch("/api/v1/webhooks/" + webhookId)
                        .with(tenantJwt(2, 2, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/webhooks/" + webhookId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"events":["at-plan-calculated","at-calc-finished"],"status":"DISABLED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.events", hasSize(2)));

        mockMvc.perform(patch("/api/v1/webhooks/" + webhookId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"http://169.254.169.254/latest"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/webhooks/" + webhookId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"ACTIVE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        when(webhookTransport.post(anyString(), anyString(), anyMap())).thenReturn(200);
        String event = """
                {"eventId":"evt-1","event":"at-plan-calculated","tenantId":"tn_1","data":{"planId":"fp_1"}}
                """;
        assertThat(webhookDeliveryService.handleEvent(event)).isEqualTo(1);
        verify(webhookTransport, times(1)).post(
                eq("https://93.184.216.34/hooks/aerotally"),
                eq(event),
                argThat((Map<String, String> headers) ->
                        "at-plan-calculated".equals(headers.get("X-AeroTally-Event"))
                                && "evt-1".equals(headers.get("X-AeroTally-Delivery"))));

        mockMvc.perform(patch("/api/v1/webhooks/" + webhookId)
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"DISABLED"}
                                """))
                .andExpect(status().isOk());
        assertThat(webhookDeliveryService.handleEvent(event)).isZero();
        verify(webhookTransport, times(1)).post(anyString(), anyString(), anyMap());
        mockMvc.perform(delete("/api/v1/webhooks/" + webhookId).with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/webhooks").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)));
    }
}
