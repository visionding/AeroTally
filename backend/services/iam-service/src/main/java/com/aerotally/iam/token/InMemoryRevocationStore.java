package com.aerotally.iam.token;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Process-local revocation set for local/memory runtime. Not shared across service processes.
 */
@Component
@Profile("memory")
public class InMemoryRevocationStore implements RevocationStore {

    private static final int CLEANUP_THRESHOLD = 1024;

    private final Map<String, Long> revokedUntilNanos = new ConcurrentHashMap<>();
    private final LongSupplier ticker;

    public InMemoryRevocationStore() {
        this(System::nanoTime);
    }

    InMemoryRevocationStore(LongSupplier ticker) {
        this.ticker = ticker;
    }

    @Override
    public void revoke(String jwtId, Duration ttl) {
        if (jwtId == null || jwtId.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        long now = ticker.getAsLong();
        if (revokedUntilNanos.size() > CLEANUP_THRESHOLD) {
            revokedUntilNanos.entrySet().removeIf(entry -> entry.getValue() <= now);
        }
        revokedUntilNanos.put(jwtId, now + ttl.toNanos());
    }

    @Override
    public boolean isRevoked(String jwtId) {
        if (jwtId == null || jwtId.isBlank()) {
            return false;
        }
        long now = ticker.getAsLong();
        Long expiresAt = revokedUntilNanos.get(jwtId);
        if (expiresAt == null) {
            return false;
        }
        if (expiresAt <= now) {
            revokedUntilNanos.remove(jwtId, expiresAt);
            return false;
        }
        return true;
    }
}
