package com.aerotally.iam.token;

import java.time.Duration;

/**
 * Access-token revocation registry keyed by jti.
 */
public interface RevocationStore {

    void revoke(String jwtId, Duration ttl);

    boolean isRevoked(String jwtId);
}
