package com.sample.jobqueue.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record QueuesResponse(
        List<QueueView> queues,
        List<WorkerView> workers
) {
    public record QueueView(String name, int depth, List<QueueJobView> jobs) {
    }

    public record QueueJobView(UUID jobId, Instant nextRunnableAt, String workerId, String currentError) {
    }

    public record WorkerView(String id, boolean idle) {
    }
}
