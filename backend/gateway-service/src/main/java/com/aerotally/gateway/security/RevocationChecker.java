package com.aerotally.gateway.security;

import reactor.core.publisher.Mono;

/**
 * Checks whether an access token jti has been revoked.
 */
public interface RevocationChecker {

    Mono<Boolean> isRevoked(String jwtId);
}
