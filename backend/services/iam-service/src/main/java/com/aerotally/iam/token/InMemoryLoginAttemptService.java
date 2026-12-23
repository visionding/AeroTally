package com.aerotally.iam.token;

import com.aerotally.iam.config.AuthProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Process-local login failure counters with lock TTL, mirroring the Redis implementation.
 */
@Component
@Profile("memory")
public class InMemoryLoginAttemptService implements LoginAttemptService {

    private static final long NANOS_PER_MINUTE = 60_000_000_000L;

    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();
    private final AuthProperties properties;
    private final LongSupplier ticker;

    @Autowired
    public InMemoryLoginAttemptService(AuthProperties properties) {
        this(properties, System::nanoTime);
    }

    InMemoryLoginAttemptService(AuthProperties properties, LongSupplier ticker) {
        this.properties = properties;
        this.ticker = ticker;
    }

    private record Attempt(int failures, long expiresAtNanos) {
    }

    @Override
    public Optional<Long> lockRemainingMinutes(String email, String ip) {
        long now = ticker.getAsLong();
        Attempt attempt = attempts.get(key(email, ip));
        if (attempt == null) {
            return Optional.empty();
        }
        if (attempt.expiresAtNanos() <= now) {
            attempts.remove(key(email, ip), attempt);
            return Optional.empty();
        }
        if (attempt.failures() < properties.getLoginMaxFailures()) {
            return Optional.empty();
        }
        long remainingNanos = attempt.expiresAtNanos() - now;
        long minutes = Math.max(1L, (remainingNanos + NANOS_PER_MINUTE - 1) / NANOS_PER_MINUTE);
        return Optional.of(minutes);
    }

    @Override
    public void recordFailure(String email, String ip) {
        long now = ticker.getAsLong();
        long ttlNanos = properties.getLoginLockTtl().toNanos();
        attempts.compute(key(email, ip), (key, current) -> {
            if (current == null || current.expiresAtNanos() <= now) {
                return new Attempt(1, now + ttlNanos);
            }
            return new Attempt(current.failures() + 1, current.expiresAtNanos());
        });
    }

    @Override
    public void clear(String email, String ip) {
        attempts.remove(key(email, ip));
    }

    private String key(String email, String ip) {
        return "auth:login:fail:" + email + ":" + ip;
    }
}
