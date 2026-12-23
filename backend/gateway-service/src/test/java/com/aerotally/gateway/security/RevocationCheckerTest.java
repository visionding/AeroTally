package com.aerotally.gateway.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RevocationCheckerTest {

    @Test
    void memoryCheckerAllowsAllTokensBecauseRevocationIsNotSharedAcrossProcesses() {
        MemoryRevocationChecker checker = new MemoryRevocationChecker();

        assertThat(checker.isRevoked("jti-1").block()).isFalse();
        assertThat(checker.isRevoked(null).block()).isFalse();
    }
}
