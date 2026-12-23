package com.aerotally.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class TraceAndIdentityHeaderFilterTest {

    private final TraceAndIdentityHeaderFilter filter = new TraceAndIdentityHeaderFilter();

    @Test
    void stripsSpoofableHeadersAndPropagatesSafeTraceId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/me")
                .header("X-Trace-Id", "client-trace-123")
                .header("X-User-Id", "999")
                .header("X-Tenant-Id", "888")
                .header("X-Roles", "PLATFORM_ADMIN")
                .header("X-Permissions", "tenant:manage")
                .header("X-Platform-Admin", "true")
                .header(HttpHeaders.AUTHORIZATION, "Bearer token")
                .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        WebFilterChain chain = mutated -> {
            forwarded.set(mutated);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        HttpHeaders headers = forwarded.get().getRequest().getHeaders();
        assertThat(headers.getFirst("X-Trace-Id")).isEqualTo("client-trace-123");
        assertThat(headers.getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer token");
        assertThat(headers.keySet()).doesNotContain("X-User-Id", "X-Tenant-Id", "X-Roles",
                "X-Permissions", "X-Platform-Admin");
        assertThat(exchange.getResponse().getHeaders().getFirst("X-Trace-Id")).isEqualTo("client-trace-123");
    }

    @Test
    void replacesUnsafeTraceIdWithUuid() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/me")
                .header("X-Trace-Id", "bad trace id with spaces")
                .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        filter.filter(exchange, mutated -> {
            forwarded.set(mutated);
            return Mono.empty();
        }).block();

        String generated = forwarded.get().getRequest().getHeaders().getFirst("X-Trace-Id");
        assertThat(generated).isNotEqualTo("bad trace id with spaces").matches("[0-9a-f-]{36}");
        assertThat(exchange.getResponse().getHeaders().getFirst("X-Trace-Id")).isEqualTo(generated);
    }
}
