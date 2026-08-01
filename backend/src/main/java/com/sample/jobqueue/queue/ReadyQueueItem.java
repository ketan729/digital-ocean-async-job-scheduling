package com.sample.jobqueue.queue;

import com.sample.jobqueue.job.Priority;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Delayed;
import java.util.concurrent.TimeUnit;

public class ReadyQueueItem implements Delayed {

    private final UUID runId;
    private final Priority priority;
    private final Instant nextRunnableAt;
    private final Instant enqueuedAt;
    private final String workerId;

    public ReadyQueueItem(UUID runId, Priority priority, Instant nextRunnableAt, Instant enqueuedAt, String workerId) {
        this.runId = runId;
        this.priority = priority;
        this.nextRunnableAt = nextRunnableAt;
        this.enqueuedAt = enqueuedAt;
        this.workerId = workerId;
    }

    public UUID getRunId() {
        return runId;
    }

    public Priority getPriority() {
        return priority;
    }

    public Instant getNextRunnableAt() {
        return nextRunnableAt;
    }

    public Instant getEnqueuedAt() {
        return enqueuedAt;
    }

    public String getWorkerId() {
        return workerId;
    }

    @Override
    public long getDelay(TimeUnit unit) {
        long delayMs = nextRunnableAt.toEpochMilli() - Instant.now().toEpochMilli();
        return unit.convert(delayMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public int compareTo(Delayed other) {
        ReadyQueueItem o = (ReadyQueueItem) other;
        int byReady = nextRunnableAt.compareTo(o.nextRunnableAt);
        if (byReady != 0) {
            return byReady;
        }
        return enqueuedAt.compareTo(o.enqueuedAt);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ReadyQueueItem that)) {
            return false;
        }
        return Objects.equals(runId, that.runId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(runId);
    }
}
