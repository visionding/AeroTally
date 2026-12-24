package com.aerotally.gateway.apikey;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyAuthFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void onlyBusinessApisAreAllowedForKeyAuthentication() {
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/flight-plans")).isTrue();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/flight-plans/compare")).isTrue();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/fleet/aircraft")).isTrue();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/airports")).isTrue();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/weather/ZSPD")).isTrue();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/api-keys")).isFalse();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/webhooks")).isFalse();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/team/members")).isFalse();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/auth/login")).isFalse();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/admin")).isFalse();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/internal/v1/api-keys/exchange")).isFalse();
        assertThat(ApiKeyAuthFilter.isBusinessPath("/api/v1/flight-plans-evil")).isFalse();
    }

    @Test
    void rateLimiterAppliesFixedWindowPerHashedKey() {
        ApiKeyRateLimiter limiter = new ApiKeyRateLimiter(2);
        assertThat(limiter.tryAcquire("key-a")).isTrue();
        assertThat(limiter.tryAcquire("key-a")).isTrue();
        assertThat(limiter.tryAcquire("key-a")).isFalse();
        assertThat(limiter.tryAcquire("key-b")).isTrue();
    }

    @Test
    void rejectsApiKeyOnManagementEndpointsWithoutCallingIam() {
        WebClient client = WebClient.builder()
                .baseUrl("http://iam")
                .exchangeFunction(request -> Mono.error(new AssertionError("must not call IAM")))
                .build();
        ApiKeyAuthFilter filter = new ApiKeyAuthFilter(client, new ApiKeyRateLimiter(60), objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/api-keys").header("X-API-Key", "atk_secret").build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void rateLimitedKeyGetsTooManyRequests() {
        ApiKeyRateLimiter limiter = new ApiKeyRateLimiter(1);
        ApiKeyAuthFilter filter = new ApiKeyAuthFilter(
                WebClient.builder().baseUrl("http://iam")
                        .exchangeFunction(request -> Mono.error(new AssertionError()))
                        .build(),
                limiter, objectMapper);
        MockServerWebExchange first = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/airports").header("X-API-Key", "atk_secret").build());
        // First request consumes the quota and then fails exchange; second is rate limited before exchange.
        filter.filter(first, ex -> Mono.empty()).block();
        MockServerWebExchange second = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/airports").header("X-API-Key", "atk_secret").build());
        filter.filter(second, ex -> Mono.empty()).block();
        assertThat(second.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void exchangesKeyAndReplacesHeaderWithBearerToken() {
        AtomicReference<String> requestedPath = new AtomicReference<>();
        WebClient client = WebClient.builder()
                .baseUrl("http://iam")
                .exchangeFunction(request -> {
                    requestedPath.set(request.url().getPath());
                    return Mono.just(ClientResponse.create(HttpStatus.OK)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .body("{\"code\":\"OK\",\"message\":\"success\",\"data\":{\"accessToken\":\"jwt-token\"}}")
                            .build());
                })
                .build();
        ApiKeyAuthFilter filter = new ApiKeyAuthFilter(client, new ApiKeyRateLimiter(60), objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.POST, "/api/v1/flight-plans/compare")
                        .header("X-API-Key", "atk_secret")
                        .build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, mutated -> {
            downstream.set(mutated);
            return Mono.empty();
        }).block();

        assertThat(requestedPath.get()).isEqualTo("/internal/v1/api-keys/exchange");
        assertThat(downstream.get()).isNotNull();
        HttpHeaders headers = downstream.get().getRequest().getHeaders();
        assertThat(headers.getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer jwt-token");
        assertThat(headers.getFirst("X-API-Key")).isNull();
    }

    @Test
    void invalidKeyGetsUnauthorized() {
        WebClient client = WebClient.builder()
                .baseUrl("http://iam")
                .exchangeFunction(request -> Mono.just(ClientResponse.create(HttpStatus.UNAUTHORIZED)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"code\":\"UNAUTHORIZED\",\"message\":\"bad key\"}")
                        .build()))
                .build();
        ApiKeyAuthFilter filter = new ApiKeyAuthFilter(client, new ApiKeyRateLimiter(60), objectMapper);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/airports").header("X-API-Key", "atk_bad").build());
        AtomicReference<Boolean> called = new AtomicReference<>(false);
        filter.filter(exchange, ex -> {
            called.set(true);
            return Mono.empty();
        }).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(called.get()).isFalse();
    }
}
