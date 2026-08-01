package com.sample.jobqueue.queue;

import com.sample.jobqueue.job.JobRun;
import com.sample.jobqueue.job.Priority;
import com.sample.jobqueue.job.RunStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueueManagerTest {

    private QueueManager queueManager;

    @BeforeEach
    void setUp() {
        queueManager = new QueueManager(new QueueFactory());
        queueManager.init();
    }

    @Test
    void enqueuePeekRemove_andDlqArePerPriority() {
        JobRun p1 = run(Priority.P1, Instant.now().minusSeconds(1));
        JobRun p2 = run(Priority.P2, Instant.now().minusSeconds(1));

        assertTrue(queueManager.enqueueReady(p1));
        assertTrue(queueManager.enqueueReady(p2));
        assertFalse(queueManager.enqueueReady(p1), "duplicate enqueue should be ignored");

        List<ReadyQueueItem> p1Batch = queueManager.peekReadyBatch(Priority.P1, 15);
        assertEquals(1, p1Batch.size());
        assertEquals(p1.getId(), p1Batch.getFirst().getRunId());

        queueManager.moveToDlq(p1.getId(), Priority.P1, "no time to process");
        assertTrue(queueManager.peekReadyBatch(Priority.P1, 15).isEmpty());

        var snapshot = queueManager.snapshot();
        assertEquals(6, snapshot.size());
        var p1Dlq = snapshot.stream().filter(s -> s.name().equals("P1_DLQ")).findFirst().orElseThrow();
        assertEquals(1, p1Dlq.depth());
        assertEquals("no time to process", p1Dlq.jobs().getFirst().currentError());

        assertTrue(queueManager.removeFromDlq(p1.getId(), Priority.P1));
        assertEquals(0, queueManager.snapshot().stream()
                .filter(s -> s.name().equals("P1_DLQ"))
                .findFirst()
                .orElseThrow()
                .depth());
    }

    @Test
    void peekReadyBatch_skipsFutureJobs() {
        JobRun future = run(Priority.P1, Instant.now().plusSeconds(60));
        queueManager.enqueueReady(future);
        assertTrue(queueManager.peekReadyBatch(Priority.P1, 15).isEmpty());
    }

    private static JobRun run(Priority priority, Instant nextRunnableAt) {
        JobRun run = new JobRun();
        run.setId(UUID.randomUUID());
        run.setDefinitionId(UUID.randomUUID());
        run.setFireIndex(1);
        run.setPriority(priority);
        run.setStatus(RunStatus.QUEUED);
        run.setNextRunnableAt(nextRunnableAt);
        run.setEnqueuedAt(Instant.now());
        run.setRetryCount(0);
        run.setErrorCount(0);
        run.setMaxRetries(3);
        run.setTimeoutMs(1000);
        run.setQueueWaitTimeoutMs(60_000);
        run.setCreatedAt(Instant.now());
        run.setUpdatedAt(Instant.now());
        run.setPayloadJson("{\"durationMs\":10}");
        return run;
    }
}
