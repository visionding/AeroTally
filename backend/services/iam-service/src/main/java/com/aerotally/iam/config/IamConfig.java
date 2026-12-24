package com.aerotally.iam.config;

import com.aerotally.common.security.jwt.JwtClaims;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.token.JwtService;
import com.aerotally.iam.token.RevocationStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AuthProperties.class, InvitationProperties.class, SsoProperties.class})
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
                    || "/api/v1/auth/select-tenant".equals(uri)
                    || "/api/v1/auth/accept-invitation".equals(uri)
                    || uri.startsWith("/api/v1/auth/sso/")
                    || "/internal/v1/api-keys/exchange".equals(uri)) {
                return null;
            }
            return delegate.resolve(request);
        };
    }

    @Bean
    public JwtDecoder jwtDecoder(JwtService jwtService, RevocationStore revocationStore,
                                 AuthProperties properties, UserAccountMapper userAccountMapper) {
        OAuth2TokenValidator<Jwt> revoked = JwtService.revokedValidator(
                jti -> properties.isRevocationCheckEnabled() && revocationStore.isRevoked(jti));
        OAuth2TokenValidator<Jwt> activeVersion = jwt -> {
            long userId;
            try {
                userId = Long.parseLong(jwt.getSubject());
            } catch (RuntimeException ex) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid subject", null));
            }
            UserAccount user = userAccountMapper.selectById(userId);
            if (user == null || !"ACTIVE".equals(user.getStatus())) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "User is disabled", null));
            }
            Number tokenVersion = jwt.getClaim(JwtClaims.TOKEN_VERSION);
            int current = user.getTokenVersion() == null ? 1 : user.getTokenVersion();
            if (tokenVersion == null || tokenVersion.intValue() != current) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "Token version has been revoked", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        return jwtService.accessTokenDecoder(new DelegatingOAuth2TokenValidator<>(revoked, activeVersion));
    }
}
