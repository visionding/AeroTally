package com.aerotally.iam.token;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class InMemorySelectionTokenStoreTest {

    private final AtomicLong clock = new AtomicLong(5_000_000_000L);
    private final InMemorySelectionTokenStore store = new InMemorySelectionTokenStore(clock::get);

    @Test
    void consumedTokenCannotBeReused() {
        store.store("jti-1", Duration.ofMinutes(5));

        assertThat(store.consume("jti-1")).isTrue();
        assertThat(store.consume("jti-1")).isFalse();
    }

    @Test
    void expiredOrUnknownTokenIsRejected() {
        store.store("jti-2", Duration.ofMinutes(5));
        clock.addAndGet(Duration.ofMinutes(5).toNanos());

        assertThat(store.consume("jti-2")).isFalse();
        assertThat(store.consume("unknown")).isFalse();
        assertThat(store.consume(null)).isFalse();
    }

    @Test
    void concurrentConsumeOnlySucceedsOnce() throws Exception {
        store.store("jti-3", Duration.ofMinutes(5));
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger successes = new java.util.concurrent.atomic.AtomicInteger();
        Thread[] threads = new Thread[8];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                try {
                    start.await();
                    if (store.consume("jti-3")) {
                        successes.incrementAndGet();
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            threads[i].start();
        }
        start.countDown();
        for (Thread thread : threads) {
            thread.join();
        }

        assertThat(successes.get()).isEqualTo(1);
    }
}
