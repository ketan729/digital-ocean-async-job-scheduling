package com.sample.jobqueue.api.dto;

import java.time.Instant;
import java.util.UUID;

public record RunSummaryResponse(
        UUID runId,
        int fireIndex,
        String status,
        Instant startedAt,
        Instant endedAt,
        String currentError
) {
}
