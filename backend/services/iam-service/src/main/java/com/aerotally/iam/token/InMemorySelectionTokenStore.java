package com.aerotally.iam.token;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Process-local single-use registry for selectionToken jti values.
 */
@Component
@Profile("memory")
public class InMemorySelectionTokenStore implements SelectionTokenStore {

    private final Map<String, Long> expiresAtNanos = new ConcurrentHashMap<>();
    private final LongSupplier ticker;

    public InMemorySelectionTokenStore() {
        this(System::nanoTime);
    }

    InMemorySelectionTokenStore(LongSupplier ticker) {
        this.ticker = ticker;
    }

    @Override
    public void store(String jwtId, Duration ttl) {
        if (jwtId == null || jwtId.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        expiresAtNanos.put(jwtId, ticker.getAsLong() + ttl.toNanos());
    }

    @Override
    public boolean consume(String jwtId) {
        if (jwtId == null || jwtId.isBlank()) {
            return false;
        }
        long now = ticker.getAsLong();
        AtomicBoolean consumed = new AtomicBoolean(false);
        expiresAtNanos.compute(jwtId, (key, expiresAt) -> {
            if (expiresAt == null) {
                return null;
            }
            if (expiresAt > now) {
                consumed.set(true);
            }
            return null;
        });
        return consumed.get();
    }
}
