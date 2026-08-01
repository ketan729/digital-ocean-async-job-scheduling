package com.sample.jobqueue.api.dto;

import java.util.List;
import java.util.UUID;

public record QueueRemoveResponse(
        List<UUID> removed,
        List<Skipped> skipped
) {
    public record Skipped(UUID jobId, String reason) {
    }
}
