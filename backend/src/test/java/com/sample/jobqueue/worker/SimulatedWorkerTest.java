package com.sample.jobqueue.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sample.jobqueue.job.JobRun;
import com.sample.jobqueue.job.Priority;
import com.sample.jobqueue.job.RunStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulatedWorkerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void execute_succeedsForSimplePayload() {
        SimulatedWorker worker = new SimulatedWorker("w1", objectMapper);
        JobRun run = baseRun("{\"durationMs\":20,\"message\":\"ok\"}");
        JobResult result = worker.execute(run);
        assertTrue(result.success());
        assertEquals("ok", result.message());
        assertTrue(worker.isIdle());
    }

    @Test
    void execute_failsUntilConfiguredAttempt() {
        SimulatedWorker worker = new SimulatedWorker("w1", objectMapper);
        JobRun run = baseRun("{\"durationMs\":10,\"failUntilAttempt\":1}");
        run.setRetryCount(0);
        JobResult first = worker.execute(run);
        assertFalse(first.success());
        assertEquals("Transient error occurred in processing", first.message());

        run.setRetryCount(1);
        JobResult second = worker.execute(run);
        assertTrue(second.success());
    }

    @Test
    void execute_timesOutWhenDurationExceedsTimeout() {
        SimulatedWorker worker = new SimulatedWorker("w1", objectMapper);
        JobRun run = baseRun("{\"durationMs\":2000}");
        run.setTimeoutMs(50);
        JobResult result = worker.execute(run);
        assertFalse(result.success());
        assertTrue(result.timeout());
    }

    private static JobRun baseRun(String payloadJson) {
        JobRun run = new JobRun();
        run.setId(UUID.randomUUID());
        run.setDefinitionId(UUID.randomUUID());
        run.setFireIndex(1);
        run.setPriority(Priority.P1);
        run.setStatus(RunStatus.RUNNING);
        run.setNextRunnableAt(Instant.now());
        run.setRetryCount(0);
        run.setErrorCount(0);
        run.setMaxRetries(3);
        run.setTimeoutMs(2000);
        run.setQueueWaitTimeoutMs(60_000);
        run.setCreatedAt(Instant.now());
        run.setUpdatedAt(Instant.now());
        run.setPayloadJson(payloadJson);
        return run;
    }
}
