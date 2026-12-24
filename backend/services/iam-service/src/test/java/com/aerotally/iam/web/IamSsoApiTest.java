package com.aerotally.iam.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamSsoApiTest {

    private static final String ISSUER = "https://idp.test";
    private static final String CLIENT_ID = "aerotally-saas";
    private static final String CLIENT_SECRET = "test-client-secret";
    private static final String CALLBACK = "http://localhost:8080/api/v1/auth/sso/mock-oidc/callback";
    private static final RSAKey SIGNING_KEY;
    private static final int IDP_PORT;
    private static final AtomicReference<String> EXPECTED_NONCE = new AtomicReference<>("");
    private static final AtomicReference<String> EXPECTED_EMAIL = new AtomicReference<>("admin@demo.aero");
    private static final AtomicReference<String> TOKEN_REQUEST_BODY = new AtomicReference<>("");
    private static final AtomicBoolean FAIL_TOKEN_EXCHANGE = new AtomicBoolean(false);

    static {
        try {
            SIGNING_KEY = new RSAKeyGenerator(2048).keyID("test-key").generate();
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            IDP_PORT = server.getAddress().getPort();
            server.createContext("/jwks", exchange -> respond(exchange, 200,
                    new JWKSet(SIGNING_KEY.toPublicJWK()).toString()));
            server.createContext("/token", IamSsoApiTest::handleToken);
            server.start();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @DynamicPropertySource
    static void ssoProperties(DynamicPropertyRegistry registry) {
        registry.add("aerotally.iam.sso.callback-base-url", () -> "http://localhost:8080");
        registry.add("aerotally.iam.sso.success-url", () -> "http://localhost:5174/sso/callback");
        registry.add("aerotally.iam.sso.failure-url", () -> "http://localhost:5174/sso/callback");
        registry.add("aerotally.iam.sso.providers[0].enabled", () -> "true");
        registry.add("aerotally.iam.sso.providers[0].code", () -> "mock-oidc");
        registry.add("aerotally.iam.sso.providers[0].name", () -> "演示企业单点登录");
        registry.add("aerotally.iam.sso.providers[0].issuer", () -> ISSUER);
        registry.add("aerotally.iam.sso.providers[0].authorization-endpoint", () -> "https://idp.test/authorize");
        registry.add("aerotally.iam.sso.providers[0].token-endpoint", () -> "http://127.0.0.1:" + IDP_PORT + "/token");
        registry.add("aerotally.iam.sso.providers[0].jwks-uri", () -> "http://127.0.0.1:" + IDP_PORT + "/jwks");
        registry.add("aerotally.iam.sso.providers[0].client-id", () -> CLIENT_ID);
        registry.add("aerotally.iam.sso.providers[0].client-secret", () -> CLIENT_SECRET);
        registry.add("aerotally.iam.sso.providers[0].redirect-uri", () -> CALLBACK);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void resetIdp() {
        EXPECTED_NONCE.set("");
        EXPECTED_EMAIL.set("admin@demo.aero");
        TOKEN_REQUEST_BODY.set("");
        FAIL_TOKEN_EXCHANGE.set(false);
    }

    @Test
    void providersListOnlyExposesConfiguredPublicMetadata() throws Exception {
        mockMvc.perform(get("/api/v1/auth/sso/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providers", hasItem(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.hasEntry("code", "mock-oidc"),
                        org.hamcrest.Matchers.hasEntry("name", "演示企业单点登录")))));
    }

    @Test
    void ssoStartBuildsPkceAuthorizationUrlAndStoresState() throws Exception {
        JsonNode start = start("mock-oidc");
        String url = start.path("data").path("authorizationUrl").asText();
        assertThat(url).startsWith("https://idp.test/authorize?");
        Map<String, String> query = queryOf(url);
        assertThat(query.get("response_type")).isEqualTo("code");
        assertThat(query.get("client_id")).isEqualTo(CLIENT_ID);
        assertThat(query.get("redirect_uri")).isEqualTo(CALLBACK);
        assertThat(query.get("scope")).isEqualTo("openid profile email");
        assertThat(query.get("code_challenge_method")).isEqualTo("S256");
        assertThat(query.get("state")).hasSizeGreaterThan(20);
        assertThat(query.get("nonce")).hasSizeGreaterThan(20);
        assertThat(query.get("code_challenge")).hasSize(43);
    }

    @Test
    void authorizationCodeFlowCreatesSessionAndTicketIsSingleUse() throws Exception {
        Map<String, String> query = queryOf(start("mock-oidc").path("data").path("authorizationUrl").asText());
        EXPECTED_NONCE.set(query.get("nonce"));

        MvcResult callback = mockMvc.perform(get("/api/v1/auth/sso/mock-oidc/callback")
                        .param("code", "auth-code-1")
                        .param("state", query.get("state")))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost:5174/sso/callback"))
                .andReturn();
        String ticketCookie = callback.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(ticketCookie)
                .contains("sso_ticket=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/api/v1/auth/sso");
        String ticket = cookieValue(ticketCookie, "sso_ticket");
        assertThat(ticket).hasSizeGreaterThan(20);

        String tokenBody = TOKEN_REQUEST_BODY.get();
        assertThat(tokenBody).contains("grant_type=authorization_code");
        assertThat(tokenBody).contains("code=auth-code-1");
        assertThat(tokenBody).contains("code_verifier=");
        assertThat(tokenBody).contains("client_id=" + CLIENT_ID);
        assertThat(tokenBody).contains("redirect_uri=");

        MvcResult exchanged = mockMvc.perform(post("/api/v1/auth/sso/exchange")
                        .cookie(new Cookie("sso_ticket", ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requiresTenantSelection").value(false))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.me.user.email").value("admin@demo.aero"))
                .andExpect(jsonPath("$.data.me.tenant.code").value("demo"))
                .andReturn();
        String setCookies = String.join("\n", exchanged.getResponse().getHeaders(HttpHeaders.SET_COOKIE));
        assertThat(setCookies).contains("refresh_token=").contains("sso_ticket=;");

        mockMvc.perform(post("/api/v1/auth/sso/exchange")
                        .cookie(new Cookie("sso_ticket", ticket)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void multiTenantSsoUserReceivesTenantSelectionToken() throws Exception {
        EXPECTED_EMAIL.set("multi@demo.aero");
        Map<String, String> query = queryOf(start("mock-oidc").path("data").path("authorizationUrl").asText());
        EXPECTED_NONCE.set(query.get("nonce"));
        MvcResult callback = mockMvc.perform(get("/api/v1/auth/sso/mock-oidc/callback")
                        .param("code", "auth-code-multi")
                        .param("state", query.get("state")))
                .andExpect(status().isFound())
                .andReturn();
        String ticket = cookieValue(callback.getResponse().getHeader(HttpHeaders.SET_COOKIE), "sso_ticket");
        mockMvc.perform(post("/api/v1/auth/sso/exchange").cookie(new Cookie("sso_ticket", ticket)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requiresTenantSelection").value(true))
                .andExpect(jsonPath("$.data.selectionToken").isNotEmpty())
                .andExpect(jsonPath("$.data.tenants", org.hamcrest.Matchers.hasSize(2)));
    }

    @Test
    void invalidStateRedirectsToFailureWithoutCallingIdp() throws Exception {
        mockMvc.perform(get("/api/v1/auth/sso/mock-oidc/callback")
                        .param("code", "auth-code-1")
                        .param("state", "unknown-state"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        org.hamcrest.Matchers.containsString("ssoError=UNAUTHORIZED")));
        assertThat(TOKEN_REQUEST_BODY.get()).isEmpty();
    }

    @Test
    void nonceMismatchRedirectsToFailureWithoutIssuingTicket() throws Exception {
        Map<String, String> query = queryOf(start("mock-oidc").path("data").path("authorizationUrl").asText());
        EXPECTED_NONCE.set("different-nonce");
        MvcResult result = mockMvc.perform(get("/api/v1/auth/sso/mock-oidc/callback")
                        .param("code", "auth-code-1")
                        .param("state", query.get("state")))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        org.hamcrest.Matchers.containsString("ssoError=UNAUTHORIZED")))
                .andReturn();
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("sso_ticket=;");
    }

    @Test
    void tokenExchangeFailureRedirectsWithServiceUnavailable() throws Exception {
        FAIL_TOKEN_EXCHANGE.set(true);
        Map<String, String> query = queryOf(start("mock-oidc").path("data").path("authorizationUrl").asText());
        EXPECTED_NONCE.set(query.get("nonce"));
        mockMvc.perform(get("/api/v1/auth/sso/mock-oidc/callback")
                        .param("code", "auth-code-1")
                        .param("state", query.get("state")))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        org.hamcrest.Matchers.containsString("ssoError=SERVICE_UNAVAILABLE")));
    }

    @Test
    void unprovisionedSsoAccountIsRejected() throws Exception {
        EXPECTED_EMAIL.set("unknown@demo.aero");
        Map<String, String> query = queryOf(start("mock-oidc").path("data").path("authorizationUrl").asText());
        EXPECTED_NONCE.set(query.get("nonce"));
        MvcResult callback = mockMvc.perform(get("/api/v1/auth/sso/mock-oidc/callback")
                        .param("code", "auth-code-unknown")
                        .param("state", query.get("state")))
                .andExpect(status().isFound())
                .andReturn();
        String ticket = cookieValue(callback.getResponse().getHeader(HttpHeaders.SET_COOKIE), "sso_ticket");
        mockMvc.perform(post("/api/v1/auth/sso/exchange").cookie(new Cookie("sso_ticket", ticket)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unknownProviderAndMissingTicketAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/auth/sso/unknown/start"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(post("/api/v1/auth/sso/exchange"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private JsonNode start(String providerCode) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/sso/" + providerCode + "/start"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static Map<String, String> queryOf(String url) {
        Map<String, String> result = new LinkedHashMap<>();
        String raw = URI.create(url).getRawQuery();
        if (raw == null) {
            return result;
        }
        for (String pair : raw.split("&")) {
            int index = pair.indexOf('=');
            if (index > 0) {
                String key = URLDecoder.decode(pair.substring(0, index), StandardCharsets.UTF_8);
                String value = URLDecoder.decode(pair.substring(index + 1), StandardCharsets.UTF_8);
                result.put(key, value);
            }
        }
        return result;
    }

    private static String cookieValue(String setCookie, String name) {
        assertThat(setCookie).contains(name + "=");
        String prefix = name + "=";
        int start = setCookie.indexOf(prefix) + prefix.length();
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }

    private static void handleToken(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        TOKEN_REQUEST_BODY.set(body);
        if (FAIL_TOKEN_EXCHANGE.get()) {
            respond(exchange, 500, "{\"error\":\"server_error\"}");
            return;
        }
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(ISSUER)
                    .subject("idp-sub-1")
                    .audience(CLIENT_ID)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(300)))
                    .claim("nonce", EXPECTED_NONCE.get())
                    .claim("email", EXPECTED_EMAIL.get())
                    .claim("email_verified", true)
                    .claim("name", "SSO 测试用户")
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(SIGNING_KEY.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(SIGNING_KEY));
            String response = "{\"access_token\":\"idp-access-token\",\"token_type\":\"Bearer\",\"id_token\":\""
                    + jwt.serialize() + "\"}";
            respond(exchange, 200, response);
        } catch (Exception ex) {
            respond(exchange, 500, "{\"error\":\"signing_failed\"}");
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
