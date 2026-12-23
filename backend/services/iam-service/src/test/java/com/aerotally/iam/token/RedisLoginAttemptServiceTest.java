package com.aerotally.iam.token;

import com.aerotally.iam.config.AuthProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisLoginAttemptServiceTest {

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private RedisLoginAttemptService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        AuthProperties properties = new AuthProperties();
        properties.setLoginMaxFailures(5);
        properties.setLoginLockTtl(Duration.ofMinutes(15));
        service = new RedisLoginAttemptService(redis, properties);
    }

    @Test
    void reportsLockOnlyWhenFailureCountReachesThreshold() {
        when(values.get(anyString())).thenReturn("4");

        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).isEmpty();
        verify(redis, never()).getExpire(anyString());

        when(values.get(anyString())).thenReturn("5");
        when(redis.getExpire(anyString())).thenReturn(900L);

        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).contains(15L);
    }

    @Test
    void recordFailureSetsTtlOnlyOnFirstFailureForBothScopes() {
        when(values.increment(anyString())).thenReturn(1L, 1L, 2L, 2L);

        service.recordFailure("a@b.c", "1.1.1.1");
        service.recordFailure("a@b.c", "1.1.1.1");

        verify(redis).expire("auth:login:fail:a@b.c:1.1.1.1", Duration.ofMinutes(15));
        verify(redis).expire("auth:login:fail:account:a@b.c", Duration.ofMinutes(15));
        verify(values, org.mockito.Mockito.times(2)).increment("auth:login:fail:a@b.c:1.1.1.1");
        verify(values, org.mockito.Mockito.times(2)).increment("auth:login:fail:account:a@b.c");
    }

    @Test
    void redisOutageFailsOpen() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(values.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(redis.delete(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).isEmpty();
        service.recordFailure("a@b.c", "1.1.1.1");
        service.clear("a@b.c", "1.1.1.1");

        verify(redis).delete(eq("auth:login:fail:a@b.c:1.1.1.1"));
        verify(redis).delete(eq("auth:login:fail:account:a@b.c"));
    }

    @Test
    void clearDeletesBothCounters() {
        service.clear("a@b.c", "1.1.1.1");
        verify(redis).delete("auth:login:fail:a@b.c:1.1.1.1");
        verify(redis).delete("auth:login:fail:account:a@b.c");
    }
}
