package com.sample.jobqueue.queue;

import com.sample.jobqueue.job.JobRun;
import com.sample.jobqueue.job.Priority;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class QueueManager {

    private final QueueFactory queueFactory;
    private Map<Priority, PriorityLane> lanes = new EnumMap<>(Priority.class);

    public QueueManager(QueueFactory queueFactory) {
        this.queueFactory = queueFactory;
    }

    @PostConstruct
    void init() {
        this.lanes = queueFactory.createAllDefaultLanes();
    }

    public PriorityLane getLane(Priority priority) {
        return lanes.get(priority);
    }

    public synchronized boolean enqueueReady(JobRun run) {
        PriorityLane lane = lanes.get(run.getPriority());
        if (lane.getReadyIndex().containsKey(run.getId()) || lane.getDlqIndex().containsKey(run.getId())) {
            return false;
        }
        Instant enqueuedAt = run.getEnqueuedAt() != null ? run.getEnqueuedAt() : Instant.now();
        ReadyQueueItem item = new ReadyQueueItem(
                run.getId(),
                run.getPriority(),
                run.getNextRunnableAt(),
                enqueuedAt,
                run.getWorkerId()
        );
        lane.getReadyIndex().put(run.getId(), item);
        lane.getReadyQueue().offer(item);
        return true;
    }

    public List<ReadyQueueItem> peekReadyBatch(Priority priority, int limit) {
        PriorityLane lane = lanes.get(priority);
        Instant now = Instant.now();
        return lane.getReadyIndex().values().stream()
                .filter(item -> !item.getNextRunnableAt().isAfter(now))
                .sorted()
                .limit(limit)
                .toList();
    }

    public synchronized boolean removeFromReady(UUID runId, Priority priority) {
        PriorityLane lane = lanes.get(priority);
        ReadyQueueItem item = lane.getReadyIndex().remove(runId);
        if (item == null) {
            return false;
        }
        lane.getReadyQueue().remove(item);
        return true;
    }

    public synchronized void moveToDlq(UUID runId, Priority priority, String reason) {
        removeFromReady(runId, priority);
        PriorityLane lane = lanes.get(priority);
        if (lane.getDlqIndex().containsKey(runId)) {
            return;
        }
        PriorityLane.DlqEntry entry = new PriorityLane.DlqEntry(runId, reason, Instant.now());
        lane.getDlqIndex().put(runId, entry);
        lane.getDlq().add(entry);
    }

    public synchronized boolean removeFromDlq(UUID runId, Priority priority) {
        PriorityLane lane = lanes.get(priority);
        PriorityLane.DlqEntry entry = lane.getDlqIndex().remove(runId);
        if (entry == null) {
            return false;
        }
        lane.getDlq().remove(entry);
        return true;
    }

    public synchronized Optional<RemovalResult> removeByQueueName(String queueName, UUID runId) {
        Priority priority = Priority.fromQueueName(queueName);
        boolean dlq = Priority.isDlq(queueName);
        if (dlq) {
            boolean removed = removeFromDlq(runId, priority);
            return removed ? Optional.of(new RemovalResult(true, null)) : Optional.of(new RemovalResult(false, "NOT_IN_QUEUE"));
        }
        boolean removed = removeFromReady(runId, priority);
        return removed ? Optional.of(new RemovalResult(true, null)) : Optional.of(new RemovalResult(false, "NOT_IN_QUEUE"));
    }

    public List<QueueSnapshot> snapshot() {
        List<QueueSnapshot> snapshots = new ArrayList<>();
        for (Priority priority : Priority.values()) {
            PriorityLane lane = lanes.get(priority);
            List<QueueJobView> readyJobs = new ArrayList<>();
            for (ReadyQueueItem item : lane.getReadyQueue()) {
                readyJobs.add(new QueueJobView(
                        item.getRunId(),
                        item.getNextRunnableAt(),
                        item.getWorkerId(),
                        null
                ));
            }
            snapshots.add(new QueueSnapshot(priority.readyQueueName(), readyJobs.size(), readyJobs));

            List<QueueJobView> dlqJobs = new ArrayList<>();
            for (PriorityLane.DlqEntry entry : lane.getDlq()) {
                dlqJobs.add(new QueueJobView(entry.runId(), entry.movedAt(), null, entry.error()));
            }
            snapshots.add(new QueueSnapshot(priority.dlqName(), dlqJobs.size(), dlqJobs));
        }
        return snapshots;
    }

    public record RemovalResult(boolean removed, String reason) {
    }

    public record QueueJobView(UUID jobId, Instant nextRunnableAt, String workerId, String currentError) {
    }

    public record QueueSnapshot(String name, int depth, List<QueueJobView> jobs) {
    }
}
