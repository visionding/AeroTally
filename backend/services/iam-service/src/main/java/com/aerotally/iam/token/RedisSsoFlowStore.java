package com.aerotally.iam.token;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis-backed single-use OIDC flow state with TTL.
 */
@Component
@Profile("!memory")
public class RedisSsoFlowStore implements SsoFlowStore {

    private static final String AUTH_PREFIX = "iam:sso:state:";
    private static final String TICKET_PREFIX = "iam:sso:ticket:";

    private final StringRedisTemplate redis;

    public RedisSsoFlowStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void storeAuthorization(String state, Authorization authorization, Duration ttl) {
        if (isBlank(state) || authorization == null || !positive(ttl)) {
            return;
        }
        String value = String.join("|", safe(authorization.providerCode()),
                safe(authorization.nonce()), safe(authorization.codeVerifier()));
        store(AUTH_PREFIX + state, value, ttl);
    }

    @Override
    public Authorization consumeAuthorization(String state) {
        String value = take(AUTH_PREFIX + state);
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\|", 3);
        if (parts.length != 3) {
            return null;
        }
        return new Authorization(parts[0], parts[1], parts[2]);
    }

    @Override
    public void storeTicket(String ticket, Ticket value, Duration ttl) {
        if (isBlank(ticket) || value == null || !positive(ttl)) {
            return;
        }
        store(TICKET_PREFIX + ticket, safe(value.email()) + "|" + safe(value.providerCode()), ttl);
    }

    @Override
    public Ticket consumeTicket(String ticket) {
        String value = take(TICKET_PREFIX + ticket);
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\|", 2);
        if (parts.length != 2) {
            return null;
        }
        return new Ticket(parts[0], parts[1]);
    }

    private void store(String key, String value, Duration ttl) {
        try {
            redis.opsForValue().set(key, value, ttl);
        } catch (DataAccessException ex) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "会话服务暂不可用，请稍后重试");
        }
    }

    private String take(String key) {
        try {
            return redis.opsForValue().getAndDelete(key);
        } catch (DataAccessException ex) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "会话服务暂不可用，请稍后重试");
        }
    }

    private static boolean positive(Duration ttl) {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String safe(String value) {
        return value == null ? "" : value.replace("|", "");
    }
}
