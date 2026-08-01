package com.sample.jobqueue.api.dto;

import java.time.Instant;
import java.util.UUID;

public record LogEntryResponse(
        Long id,
        UUID runId,
        Integer fireIndex,
        Instant at,
        String level,
        int attempt,
        String workerId,
        String message
) {
}
