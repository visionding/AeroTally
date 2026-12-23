package com.aerotally.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TokenRevocationCheckerTest {

    private final ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);

    @Test
    void detectsRevokedJti() {
        when(redis.hasKey("auth:revoked:jti-1")).thenReturn(Mono.just(true));
        TokenRevocationChecker checker = new TokenRevocationChecker(redis, true, Duration.ofMillis(100));

        assertThat(checker.isRevoked("jti-1").block()).isTrue();
    }

    @Test
    void returnsFalseWhenNotRevokedOrJtiMissing() {
        when(redis.hasKey("auth:revoked:jti-2")).thenReturn(Mono.just(false));
        TokenRevocationChecker checker = new TokenRevocationChecker(redis, true, Duration.ofMillis(100));

        assertThat(checker.isRevoked("jti-2").block()).isFalse();
        assertThat(checker.isRevoked(null).block()).isFalse();
        assertThat(checker.isRevoked("").block()).isFalse();
    }

    @Test
    void failsOpenWhenRedisErrorsOrTimesOut() {
        when(redis.hasKey("auth:revoked:err")).thenReturn(Mono.error(new RuntimeException("down")));
        when(redis.hasKey("auth:revoked:slow")).thenReturn(Mono.never());
        TokenRevocationChecker checker = new TokenRevocationChecker(redis, true, Duration.ofMillis(20));

        assertThat(checker.isRevoked("err").block()).isFalse();
        assertThat(checker.isRevoked("slow").block()).isFalse();
    }

    @Test
    void disabledSkipsRedis() {
        TokenRevocationChecker checker = new TokenRevocationChecker(redis, false, Duration.ofMillis(100));

        assertThat(checker.isRevoked("jti-1").block()).isFalse();
        verify(redis, never()).hasKey("auth:revoked:jti-1");
    }
}
