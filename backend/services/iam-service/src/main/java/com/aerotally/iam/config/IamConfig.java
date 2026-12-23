package com.aerotally.iam.config;

import com.aerotally.iam.token.JwtService;
import com.aerotally.iam.token.RevocationStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
public class IamConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Public auth endpoints must not fail on a stale Authorization header: login/refresh are permitAll,
     * and select-tenant carries a one-time selection token validated by the controller itself.
     * Every other endpoint still requires a normal access token.
     */
    @Bean
    public BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> {
            String uri = request.getRequestURI();
            if ("/api/v1/auth/login".equals(uri) || "/api/v1/auth/refresh".equals(uri)
                    || "/api/v1/auth/select-tenant".equals(uri)) {
                return null;
            }
            return delegate.resolve(request);
        };
    }

    @Bean
    public JwtDecoder jwtDecoder(JwtService jwtService, RevocationStore revocationStore, AuthProperties properties) {
        return jwtService.accessTokenDecoder(JwtService.revokedValidator(
                jti -> properties.isRevocationCheckEnabled() && revocationStore.isRevoked(jti)));
    }
}
