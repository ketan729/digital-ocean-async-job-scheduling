package com.sample.jobqueue.api.dto;

import java.time.Instant;
import java.util.UUID;

public record RunResponse(
        UUID jobId,
        UUID definitionId,
        int fireIndex,
        String status,
        String priority,
        String workerId,
        String lockedBy,
        Instant leaseUntil,
        int maxRetries,
        int retryCount,
        int errorCount,
        String currentError,
        long timeoutMs,
        long queueWaitTimeoutMs,
        Instant nextRunnableAt,
        Instant startedAt,
        Instant endedAt,
        Instant createdAt,
        Instant updatedAt,
        Object payload
) {
}
