package com.sample.jobqueue.api.dto;

import java.util.List;
import java.util.UUID;

public record LogsResponse(
        UUID jobId,
        UUID definitionId,
        List<LogEntryResponse> logs
) {
}
