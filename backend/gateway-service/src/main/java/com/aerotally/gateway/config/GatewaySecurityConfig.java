package com.aerotally.gateway.config;

import com.aerotally.gateway.security.RevocationChecker;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Edge authentication: verifies JWT via iam JWKS, enforces issuer/audience/revocation, CORS, and route access.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri:http://localhost:8081/.well-known/jwks.json}") String jwkSetUri,
            @Value("${aerotally.security.issuer:at-iam}") String issuer,
            @Value("${aerotally.security.audience:at-api}") String audience,
            RevocationChecker revocationChecker) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> defaults = JwtValidators.createDefaultWithIssuer(issuer);
        OAuth2TokenValidator<Jwt> aud = new JwtClaimValidator<>("aud",
                (Collection<String> value) -> value != null && value.contains(audience));
        OAuth2TokenValidator<Jwt> selectionTokenBlocker = jwt -> {
            List<String> tokenAudience = jwt.getAudience();
            if (tokenAudience != null && tokenAudience.contains("at-tenant-select")) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "selection token cannot be used as access token", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(defaults, aud, selectionTokenBlocker));
        return token -> decoder.decode(token)
                .flatMap(jwt -> revocationChecker.isRevoked(jwt.getId())
                        .flatMap(revoked -> revoked
                                ? Mono.error(new BadJwtException("Token has been revoked"))
                                : Mono.just(jwt)));
    }

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            ReactiveJwtDecoder jwtDecoder,
            CorsConfigurationSource corsConfigurationSource,
            ObjectMapper objectMapper) {
        ReactiveJwtAuthenticationConverter jwtAuthenticationConverter = new ReactiveJwtAuthenticationConverter();
        jwtAuthenticationConverter.setJwtGrantedAuthoritiesConverter(jwt -> Flux.fromIterable(authoritiesOf(jwt)));
        ServerBearerTokenAuthenticationConverter delegateBearerConverter =
                new ServerBearerTokenAuthenticationConverter();
        ServerAuthenticationConverter bearerTokenConverter = exchange -> {
            String path = exchange.getRequest().getPath().pathWithinApplication().value();
            if ("/api/v1/auth/login".equals(path) || "/api/v1/auth/refresh".equals(path)
                    || "/api/v1/auth/select-tenant".equals(path)
                    || "/api/v1/auth/accept-invitation".equals(path)
                    || path.startsWith("/api/v1/auth/sso/")) {
                // Public auth endpoints: refresh uses the cookie, select-tenant uses a one-time selection token
                // validated by iam-service. Never let a stale/invalid Authorization header block them.
                return Mono.empty();
            }
            return delegateBearerConverter.convert(exchange);
        };
        ServerAuthenticationEntryPoint entryPoint =
                (exchange, ex) -> writeError(exchange, objectMapper, HttpStatus.UNAUTHORIZED,
                        "UNAUTHORIZED", "未认证或登录已失效");
        ServerAccessDeniedHandler accessDeniedHandler =
                (exchange, ex) -> writeError(exchange, objectMapper, HttpStatus.FORBIDDEN,
                        "FORBIDDEN", "无权访问该资源");

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(
                                "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/select-tenant",
                                "/api/v1/auth/accept-invitation",
                                "/api/v1/auth/sso/**",
                                "/.well-known/jwks.json",
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/info",
                                "/api-docs"
                        ).permitAll()
                        .pathMatchers("/internal/**").denyAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenConverter(bearerTokenConverter)
                        .jwt(jwt -> jwt
                                .jwtDecoder(jwtDecoder)
                                .jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${aerotally.gateway.cors-allowed-origins:http://localhost:5173,http://localhost:5174}") String origins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "X-API-Key", "Content-Type", "Idempotency-Key", "X-Trace-Id", "X-Requested-With"));
        configuration.setExposedHeaders(List.of("X-Trace-Id", "Content-Disposition"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private static Mono<Void> writeError(org.springframework.web.server.ServerWebExchange exchange,
                                         ObjectMapper objectMapper,
                                         HttpStatus status, String code, String message) {
        ServerHttpResponse response = exchange.getResponse();
        String traceId = response.getHeaders().getFirst("X-Trace-Id");
        if (traceId == null) {
            traceId = exchange.getRequest().getHeaders().getFirst("X-Trace-Id");
        }
        if (traceId == null) {
            traceId = "";
        }
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("details", List.of());
        body.put("traceId", traceId);
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(body);
            return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
        } catch (Exception ex) {
            return Mono.error(ex);
        }
    }

    private static List<org.springframework.security.core.GrantedAuthority> authoritiesOf(Jwt jwt) {
        List<org.springframework.security.core.GrantedAuthority> authorities = new ArrayList<>();
        for (String permission : claimList(jwt, "permissions")) {
            authorities.add(new org.springframework.security.core.authority.SimpleGrantedAuthority(permission));
        }
        for (String role : claimList(jwt, "roles")) {
            authorities.add(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + role));
        }
        return authorities;
    }

    private static List<String> claimList(Jwt jwt, String name) {
        Object raw = jwt.getClaim(name);
        if (!(raw instanceof Collection<?> collection)) {
            return List.of();
        }
        return collection.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
    }
}
