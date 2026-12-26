package com.lec.spring.security;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static com.lec.spring.security.LoginAttemptLimiter.*;
import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptLimiterTest {
    private Instant now = Instant.parse("2026-12-24T00:00:00Z");
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(new Clock() {
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    });

    @Test void sixthAttemptIsBlockedUntilWindowEndsAndOthersAreUnaffected() {
        for (int i = 0; i < MAX_PER_ACCOUNT; i++) assertThat(limiter.tryAcquire("alice", "1.1.1.1")).isTrue();
        assertThat(limiter.tryAcquire(" ALICE ", "1.1.1.1")).isFalse();
        assertThat(limiter.tryAcquire("alice", "2.2.2.2")).isTrue();
        assertThat(limiter.tryAcquire("bob", "1.1.1.1")).isTrue();
        now = now.plus(WINDOW);
        assertThat(limiter.tryAcquire("alice", "1.1.1.1")).isTrue();
    }

    @Test void manyUsernamesFromOneIpAreBlocked() {
        for (int i = 0; i < MAX_PER_IP; i++) assertThat(limiter.tryAcquire("user" + i, "1.1.1.1")).isTrue();
        assertThat(limiter.tryAcquire("another", "1.1.1.1")).isFalse();
    }

    @Test void successfulLoginsAreNotCounted() {
        for (int i = 0; i < MAX_PER_IP * 2; i++) {
            assertThat(limiter.tryAcquire("alice", "1.1.1.1")).isTrue();
            limiter.succeeded("alice", "1.1.1.1");
        }
    }

    @Test void parallelAttemptsCannotExceedLimit() throws Exception {
        AtomicInteger allowed = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(16);
        for (int i = 0; i < 200; i++) pool.submit(() -> { if (limiter.tryAcquire("alice", "1.1.1.1")) allowed.incrementAndGet(); });
        pool.shutdown();
        assertThat(pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(allowed).hasValue(MAX_PER_ACCOUNT);
    }

    @Test void passwordPolicyLimitsLength() {
        assertThat(PasswordPolicy.rejectReason(null)).isNotNull();
        assertThat(PasswordPolicy.rejectReason("1234567")).isNotNull();
        assertThat(PasswordPolicy.rejectReason("12345678")).isNull();
        assertThat(PasswordPolicy.rejectReason("a".repeat(72))).isNull();
        assertThat(PasswordPolicy.rejectReason("가".repeat(25))).isNotNull();
    }
}
