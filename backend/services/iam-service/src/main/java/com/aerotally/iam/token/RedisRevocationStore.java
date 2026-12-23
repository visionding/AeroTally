package com.aerotally.iam.token;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis-backed revocation set keyed by jti. Redis outages fail open (tokens keep their short TTL).
 */
@Component
@Profile("!memory")
public class RedisRevocationStore implements RevocationStore {

    private static final Logger log = LoggerFactory.getLogger(RedisRevocationStore.class);

    private final StringRedisTemplate redis;

    public RedisRevocationStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void revoke(String jwtId, Duration ttl) {
        if (jwtId == null || jwtId.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            redis.opsForValue().set(key(jwtId), "1", ttl);
        } catch (DataAccessException ex) {
            log.warn("Failed to persist token revocation (jti={}): {}", jwtId, ex.getMessage());
        }
    }

    @Override
    public boolean isRevoked(String jwtId) {
        if (jwtId == null || jwtId.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redis.hasKey(key(jwtId)));
        } catch (DataAccessException ex) {
            log.warn("Revocation lookup unavailable (jti={}): {}", jwtId, ex.getMessage());
            return false;
        }
    }

    private String key(String jwtId) {
        return "auth:revoked:" + jwtId;
    }
}
