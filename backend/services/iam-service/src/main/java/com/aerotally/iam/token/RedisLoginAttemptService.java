package com.aerotally.iam.token;

import com.aerotally.iam.config.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Login brute-force protection with both per email+IP and per-account failure counters in Redis
 * (5 failures → 15 min lock), so rotating IPs cannot bypass the account limit.
 * Redis outages fail open so that login availability is not tied to the cache (documented demo trade-off).
 */
@Component
@Profile("!memory")
public class RedisLoginAttemptService implements LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(RedisLoginAttemptService.class);

    private final StringRedisTemplate redis;
    private final AuthProperties properties;

    public RedisLoginAttemptService(StringRedisTemplate redis, AuthProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Override
    public Optional<Long> lockRemainingMinutes(String email, String ip) {
        Optional<Long> accountLock = remainingMinutes(accountKey(email));
        if (accountLock.isPresent()) {
            return accountLock;
        }
        return remainingMinutes(pairKey(email, ip));
    }

    private Optional<Long> remainingMinutes(String key) {
        try {
            String raw = redis.opsForValue().get(key);
            long failures = raw == null ? 0L : Long.parseLong(raw);
            if (isLockedOut(failures)) {
                Long ttlSeconds = redis.getExpire(key);
                if (ttlSeconds != null && ttlSeconds > 0) {
                    return Optional.of(Math.max(1, (ttlSeconds + 59) / 60));
                }
            }
        } catch (DataAccessException ex) {
            log.warn("Login attempt lookup unavailable: {}", ex.getMessage());
        } catch (NumberFormatException ex) {
            log.warn("Unexpected login attempt counter value: {}", ex.getMessage());
        }
        return Optional.empty();
    }

    @Override
    public void recordFailure(String email, String ip) {
        increment(pairKey(email, ip));
        increment(accountKey(email));
    }

    private void increment(String key) {
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, properties.getLoginLockTtl());
            }
        } catch (DataAccessException ex) {
            log.warn("Login attempt counter unavailable: {}", ex.getMessage());
        }
    }

    @Override
    public void clear(String email, String ip) {
        for (String key : List.of(pairKey(email, ip), accountKey(email))) {
            try {
                redis.delete(key);
            } catch (DataAccessException ex) {
                log.warn("Login attempt counter cleanup unavailable: {}", ex.getMessage());
            }
        }
    }

    private boolean isLockedOut(long failures) {
        return failures >= properties.getLoginMaxFailures();
    }

    private String pairKey(String email, String ip) {
        return "auth:login:fail:" + email + ":" + ip;
    }

    private String accountKey(String email) {
        return "auth:login:fail:account:" + email;
    }
}
