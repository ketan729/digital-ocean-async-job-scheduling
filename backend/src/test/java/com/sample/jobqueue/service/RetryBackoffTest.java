package com.sample.jobqueue.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RetryBackoffTest {

    @Test
    void nextAttemptAt_usesExponentialBaseWithJitter() {
        Instant now = Instant.parse("2026-08-01T00:00:00Z");

        Instant attempt0 = RetryBackoff.nextAttemptAt(now, 0);
        long delay0 = Duration.between(now, attempt0).toMillis();
        assertTrue(delay0 >= 1000 && delay0 < 2000, "retry 0 should be 1s + jitter");

        Instant attempt1 = RetryBackoff.nextAttemptAt(now, 1);
        long delay1 = Duration.between(now, attempt1).toMillis();
        assertTrue(delay1 >= 2000 && delay1 < 3000, "retry 1 should be 2s + jitter");

        Instant attempt2 = RetryBackoff.nextAttemptAt(now, 2);
        long delay2 = Duration.between(now, attempt2).toMillis();
        assertTrue(delay2 >= 4000 && delay2 < 5000, "retry 2 should be 4s + jitter");
    }
}
