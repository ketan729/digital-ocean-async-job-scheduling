package com.sample.jobqueue.api.dto;

import java.time.Instant;
import java.util.UUID;

public record JobSubmitResponse(
        UUID jobId,
        UUID definitionId,
        UUID runId,
        String status,
        String runStatus,
        String priority,
        String scheduleType,
        Instant nextFireAt,
        Instant scheduleEndAt,
        int maxRuns,
        int runCount,
        Instant createdAt
) {
}
