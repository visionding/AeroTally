package com.aerotally.iam.token;

import java.time.Duration;

/**
 * Single-use registry for selectionToken jti values with TTL.
 */
public interface SelectionTokenStore {

    void store(String jwtId, Duration ttl);

    /**
     * @return true when the jti existed and was consumed by this call
     */
    boolean consume(String jwtId);
}
