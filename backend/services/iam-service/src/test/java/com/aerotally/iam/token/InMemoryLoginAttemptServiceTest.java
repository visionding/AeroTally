package com.aerotally.iam.token;

import com.aerotally.iam.config.AuthProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryLoginAttemptServiceTest {

    private final AtomicLong clock = new AtomicLong(0L);
    private AuthProperties properties;
    private InMemoryLoginAttemptService service;

    @BeforeEach
    void setUp() {
        properties = new AuthProperties();
        properties.setLoginMaxFailures(5);
        properties.setLoginLockTtl(Duration.ofMinutes(15));
        service = new InMemoryLoginAttemptService(properties, clock::get);
    }

    @Test
    void locksOnlyWhenThresholdReachedAndCountsDownMinutes() {
        for (int i = 0; i < 4; i++) {
            service.recordFailure("a@b.c", "1.1.1.1");
        }
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).isEmpty();

        service.recordFailure("a@b.c", "1.1.1.1");
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).contains(15L);

        clock.addAndGet(Duration.ofSeconds(30).toNanos());
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).contains(15L);

        clock.addAndGet(Duration.ofMinutes(14).plusSeconds(29).toNanos());
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).contains(1L);

        clock.addAndGet(Duration.ofSeconds(1).toNanos());
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).isEmpty();
    }

    @Test
    void ttlIsSetFromFirstFailureAndAccountIsLockedAcrossIps() {
        service.recordFailure("a@b.c", "1.1.1.1");
        clock.addAndGet(Duration.ofMinutes(10).toNanos());
        for (int i = 0; i < 4; i++) {
            service.recordFailure("a@b.c", "1.1.1.1");
        }
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).contains(5L);
        assertThat(service.lockRemainingMinutes("a@b.c", "2.2.2.2")).contains(5L);

        clock.addAndGet(Duration.ofMinutes(5).toNanos());
        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).isEmpty();
        assertThat(service.lockRemainingMinutes("a@b.c", "2.2.2.2")).isEmpty();
    }

    @Test
    void accountThresholdAppliesAcrossDifferentIps() {
        for (int i = 0; i < 4; i++) {
            service.recordFailure("a@b.c", "1.1.1.1");
        }
        service.recordFailure("a@b.c", "2.2.2.2");

        assertThat(service.lockRemainingMinutes("a@b.c", "3.3.3.3")).contains(15L);
    }

    @Test
    void clearRemovesBothCounters() {
        for (int i = 0; i < 5; i++) {
            service.recordFailure("a@b.c", "1.1.1.1");
        }
        service.clear("a@b.c", "1.1.1.1");

        assertThat(service.lockRemainingMinutes("a@b.c", "1.1.1.1")).isEmpty();
        assertThat(service.lockRemainingMinutes("a@b.c", "2.2.2.2")).isEmpty();
    }
}
