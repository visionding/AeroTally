package com.aerotally.gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Local/memory runtime: revocation data written by iam-service is process-local and cannot be read by the gateway.
 * Revoked access tokens therefore remain valid until their short TTL (15 min) expires.
 */
@Component
@Profile("memory")
public class MemoryRevocationChecker implements RevocationChecker {

    private static final Logger log = LoggerFactory.getLogger(MemoryRevocationChecker.class);

    public MemoryRevocationChecker() {
        log.warn("memory profile: cross-process token revocation is disabled; access tokens stay valid until expiry");
    }

    @Override
    public Mono<Boolean> isRevoked(String jwtId) {
        return Mono.just(false);
    }
}
