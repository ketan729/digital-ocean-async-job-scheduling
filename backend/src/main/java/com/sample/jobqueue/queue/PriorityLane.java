package com.sample.jobqueue.queue;

import com.sample.jobqueue.job.Priority;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.DelayQueue;

public class PriorityLane {

    private final Priority priority;
    private final DelayQueue<ReadyQueueItem> readyQueue = new DelayQueue<>();
    private final Map<UUID, ReadyQueueItem> readyIndex = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<DlqEntry> dlq = new ConcurrentLinkedQueue<>();
    private final Map<UUID, DlqEntry> dlqIndex = new ConcurrentHashMap<>();

    public PriorityLane(Priority priority) {
        this.priority = priority;
    }

    public Priority getPriority() {
        return priority;
    }

    public DelayQueue<ReadyQueueItem> getReadyQueue() {
        return readyQueue;
    }

    public Map<UUID, ReadyQueueItem> getReadyIndex() {
        return readyIndex;
    }

    public ConcurrentLinkedQueue<DlqEntry> getDlq() {
        return dlq;
    }

    public Map<UUID, DlqEntry> getDlqIndex() {
        return dlqIndex;
    }

    public record DlqEntry(UUID runId, String error, java.time.Instant movedAt) {
    }
}
