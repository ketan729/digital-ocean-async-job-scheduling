package com.sample.jobqueue.service;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

public final class RetryBackoff {

    private RetryBackoff() {
    }

    /**
     * Delay = 2^retryCount + jitter seconds, jitter in [0,1).
     * retryCount is failures so far before scheduling next attempt (0 -> ~1s, 1 -> ~2s, 2 -> ~4s).
     */
    public static Instant nextAttemptAt(Instant now, int retryCount) {
        double jitter = ThreadLocalRandom.current().nextDouble();
        double seconds = Math.pow(2, retryCount) + jitter;
        long millis = Math.round(seconds * 1000);
        return now.plus(Duration.ofMillis(millis));
    }
}
