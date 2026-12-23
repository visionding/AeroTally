package com.aerotally.iam.token;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryRevocationStoreTest {

    private final AtomicLong clock = new AtomicLong(1_000_000_000L);
    private final InMemoryRevocationStore store = new InMemoryRevocationStore(clock::get);

    @Test
    void revokesUntilTtlExpires() {
        store.revoke("jti-1", Duration.ofSeconds(10));

        assertThat(store.isRevoked("jti-1")).isTrue();
        clock.addAndGet(Duration.ofSeconds(9).toNanos());
        assertThat(store.isRevoked("jti-1")).isTrue();
        clock.addAndGet(Duration.ofSeconds(1).toNanos());
        assertThat(store.isRevoked("jti-1")).isFalse();
    }

    @Test
    void ignoresInvalidInputs() {
        store.revoke(null, Duration.ofMinutes(1));
        store.revoke("jti-2", Duration.ZERO);
        store.revoke("jti-3", Duration.ofSeconds(-1));

        assertThat(store.isRevoked(null)).isFalse();
        assertThat(store.isRevoked(" ")).isFalse();
        assertThat(store.isRevoked("jti-2")).isFalse();
        assertThat(store.isRevoked("jti-3")).isFalse();
    }
}
