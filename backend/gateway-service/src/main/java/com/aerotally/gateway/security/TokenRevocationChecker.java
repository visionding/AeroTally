package com.aerotally.gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Checks the shared revocation set ({@code auth:revoked:{jti}}) written by iam-service on logout.
 * Redis outages fail open: access tokens keep their short TTL as the safety net.
 */
@Component
@Profile("!memory")
public class TokenRevocationChecker implements RevocationChecker {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationChecker.class);
    private static final String KEY_PREFIX = "auth:revoked:";

    private final ReactiveStringRedisTemplate redis;
    private final boolean enabled;
    private final Duration timeout;

    public TokenRevocationChecker(ReactiveStringRedisTemplate redis,
                                  @Value("${aerotally.security.revocation-check-enabled:true}") boolean enabled,
                                  @Value("${aerotally.security.revocation-timeout:500ms}") Duration timeout) {
        this.redis = redis;
        this.enabled = enabled;
        this.timeout = timeout;
    }

    @Override
    public Mono<Boolean> isRevoked(String jwtId) {
        if (!enabled || jwtId == null || jwtId.isBlank()) {
            return Mono.just(false);
        }
        return redis.hasKey(KEY_PREFIX + jwtId)
                .timeout(timeout)
                .onErrorResume(ex -> {
                    log.warn("Revocation lookup unavailable (jti={}): {}", jwtId, ex.getMessage());
                    return Mono.just(false);
                });
    }
}
