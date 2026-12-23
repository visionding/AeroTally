package com.aerotally.gateway.filter;

import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Injects {@code X-Trace-Id}, strips client-supplied identity headers so that services
 * derive identity exclusively from the verified JWT, and overwrites forwarding headers
 * with the address observed at the gateway so downstream services never trust a
 * client-supplied {@code X-Forwarded-For}. Runs as a WebFilter ahead of Spring Security
 * so even gateway-generated 401/403 responses carry the trace id.
 */
@Component
public class TraceAndIdentityHeaderFilter implements WebFilter, Ordered {

    public static final String TRACE_HEADER = "X-Trace-Id";
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");
    private static final List<String> SPOOFABLE_IDENTITY_HEADERS = List.of(
            "X-Tenant-Id", "X-Tenant-Code", "X-User-Id", "X-Roles", "X-Permissions", "X-Platform-Admin"
    );
    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final List<String> UNTRUSTED_FORWARDING_HEADERS = List.of(
            FORWARDED_FOR, "X-Real-IP", "Forwarded"
    );

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String incoming = request.getHeaders().getFirst(TRACE_HEADER);
        String traceId = incoming != null && SAFE_TRACE_ID.matcher(incoming).matches()
                ? incoming
                : UUID.randomUUID().toString();
        exchange.getResponse().getHeaders().set(TRACE_HEADER, traceId);

        String clientIp = clientIp(request);
        ServerHttpRequest mutated = request.mutate().headers(headers -> {
            for (String header : SPOOFABLE_IDENTITY_HEADERS) {
                headers.remove(header);
            }
            for (String header : UNTRUSTED_FORWARDING_HEADERS) {
                headers.remove(header);
            }
            if (clientIp != null) {
                headers.set(FORWARDED_FOR, clientIp);
            }
            headers.set(TRACE_HEADER, traceId);
        }).build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    private static String clientIp(ServerHttpRequest request) {
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote == null) {
            return null;
        }
        InetAddress address = remote.getAddress();
        if (address != null) {
            return address.getHostAddress();
        }
        String host = remote.getHostString();
        return host == null || host.isBlank() ? null : host;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
