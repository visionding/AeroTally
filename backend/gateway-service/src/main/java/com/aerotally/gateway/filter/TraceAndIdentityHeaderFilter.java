package com.aerotally.gateway.filter;

import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Injects {@code X-Trace-Id} and strips client-supplied identity headers so that services
 * derive identity exclusively from the verified JWT. Runs as a WebFilter ahead of Spring
 * Security so even gateway-generated 401/403 responses carry the trace id.
 */
@Component
public class TraceAndIdentityHeaderFilter implements WebFilter, Ordered {

    public static final String TRACE_HEADER = "X-Trace-Id";
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");
    private static final List<String> SPOOFABLE_IDENTITY_HEADERS = List.of(
            "X-Tenant-Id", "X-Tenant-Code", "X-User-Id", "X-Roles", "X-Permissions", "X-Platform-Admin"
    );

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String incoming = request.getHeaders().getFirst(TRACE_HEADER);
        String traceId = incoming != null && SAFE_TRACE_ID.matcher(incoming).matches()
                ? incoming
                : UUID.randomUUID().toString();
        exchange.getResponse().getHeaders().set(TRACE_HEADER, traceId);

        ServerHttpRequest mutated = request.mutate().headers(headers -> {
            for (String header : SPOOFABLE_IDENTITY_HEADERS) {
                headers.remove(header);
            }
            headers.set(TRACE_HEADER, traceId);
        }).build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
