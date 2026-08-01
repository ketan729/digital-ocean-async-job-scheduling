package com.sample.jobqueue.api.dto;

import java.time.Instant;
import java.util.UUID;

public record DefinitionResponse(
        UUID definitionId,
        String name,
        String status,
        String priority,
        String scheduleType,
        String cronExpression,
        Instant scheduleStartAt,
        Instant scheduleEndAt,
        Instant nextFireAt,
        Instant lastFireAt,
        int maxRuns,
        int runCount,
        String workerId,
        int maxRetries,
        long timeoutMs,
        long queueWaitTimeoutMs,
        UUID latestRunId,
        Instant createdAt,
        Instant updatedAt
) {
}
