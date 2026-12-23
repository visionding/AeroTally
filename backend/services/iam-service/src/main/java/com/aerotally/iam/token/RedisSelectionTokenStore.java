package com.aerotally.iam.token;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis-backed single-use registry with TTL.
 */
@Component
@Profile("!memory")
public class RedisSelectionTokenStore implements SelectionTokenStore {

    private final StringRedisTemplate redis;

    public RedisSelectionTokenStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void store(String jwtId, Duration ttl) {
        try {
            redis.opsForValue().set(key(jwtId), "1", ttl);
        } catch (DataAccessException ex) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "会话服务暂不可用，请稍后重试");
        }
    }

    @Override
    public boolean consume(String jwtId) {
        try {
            return Boolean.TRUE.equals(redis.delete(key(jwtId)));
        } catch (DataAccessException ex) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "会话服务暂不可用，请稍后重试");
        }
    }

    private String key(String jwtId) {
        return "auth:selection:" + jwtId;
    }
}
