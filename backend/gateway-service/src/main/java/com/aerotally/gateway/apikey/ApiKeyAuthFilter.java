package com.aerotally.gateway.apikey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts {@code X-API-Key} requests into short-lived bearer tokens via iam-service, enforcing that keys are
 * only usable on business APIs (never admin/management endpoints) and applying per-key rate limits.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyAuthFilter implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthFilter.class);
    public static final String API_KEY_HEADER = "X-API-Key";
    private static final String EXCHANGE_PATH = "/internal/v1/api-keys/exchange";
    private static final List<String> BUSINESS_PREFIXES = List.of(
            "/api/v1/flight-plans", "/api/v1/calc-jobs", "/api/v1/fleet",
            "/api/v1/navdata", "/api/v1/airports", "/api/v1/airways", "/api/v1/waypoints", "/api/v1/airac",
            "/api/v1/aircraft-types", "/api/v1/fuel-policies",
            "/api/v1/weather", "/api/v1/notams");

    private final WebClient webClient;
    private final ApiKeyRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    @Autowired
    public ApiKeyAuthFilter(@Value("${aerotally.gateway.iam-uri:http://localhost:8081}") String iamUri,
                            ApiKeyRateLimiter rateLimiter,
                            ObjectMapper objectMapper) {
        this(WebClient.builder().baseUrl(iamUri).build(), rateLimiter, objectMapper);
    }

    ApiKeyAuthFilter(WebClient webClient, ApiKeyRateLimiter rateLimiter, ObjectMapper objectMapper) {
        this.webClient = webClient;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String apiKey = request.getHeaders().getFirst(API_KEY_HEADER);
        if (apiKey == null || apiKey.isBlank()) {
            return chain.filter(exchange);
        }
        String path = request.getPath().pathWithinApplication().value();
        if (!isBusinessPath(path)) {
            return writeError(exchange, HttpStatus.FORBIDDEN, "FORBIDDEN", "API Key 仅可用于业务 API");
        }
        if (!rateLimiter.tryAcquire(apiKey.trim())) {
            return writeError(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "API Key 请求过于频繁，请稍后重试");
        }
        Map<String, String> body = Map.of("key", apiKey.trim());
        return webClient.post()
                .uri(EXCHANGE_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchangeToMono(response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .map(payload -> new ExchangeOutcome(response.statusCode().value(), payload)))
                .flatMap(outcome -> {
                    String token = outcome.status() == 200 ? accessToken(outcome.body()) : null;
                    if (token == null || token.isBlank()) {
                        return writeError(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "API Key 无效或已过期");
                    }
                    ServerHttpRequest mutated = request.mutate().headers(headers -> {
                        headers.remove(API_KEY_HEADER);
                        headers.remove(HttpHeaders.AUTHORIZATION);
                        headers.setBearerAuth(token);
                    }).build();
                    return chain.filter(exchange.mutate().request(mutated).build());
                })
                .onErrorResume(ex -> {
                    log.warn("API key exchange failed: {}", ex.getMessage());
                    return writeError(exchange, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                            "API Key 校验服务暂不可用，请稍后重试");
                });
    }

    private String accessToken(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            return root.path("data").path("accessToken").asText(null);
        } catch (Exception ex) {
            return null;
        }
    }

    public static boolean isBusinessPath(String path) {
        if (path == null) {
            return false;
        }
        for (String prefix : BUSINESS_PREFIXES) {
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                return true;
            }
        }
        return false;
    }

    private Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, String code, String message) {
        ServerHttpResponse response = exchange.getResponse();
        String traceId = response.getHeaders().getFirst("X-Trace-Id");
        if (traceId == null) {
            traceId = exchange.getRequest().getHeaders().getFirst("X-Trace-Id");
        }
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        payload.put("details", List.of());
        payload.put("traceId", traceId == null ? "" : traceId);
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(payload);
            return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
        } catch (Exception ex) {
            return Mono.error(ex);
        }
    }

    private record ExchangeOutcome(int status, String body) {
    }
}
