package com.sample.jobqueue.worker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sample.jobqueue.job.JobRun;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class SimulatedWorker implements Worker {

    private final String id;
    private final ObjectMapper objectMapper;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final ExecutorService executor;

    public SimulatedWorker(String id, ObjectMapper objectMapper) {
        this.id = id;
        this.objectMapper = objectMapper;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "worker-" + id);
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public boolean isIdle() {
        return !busy.get();
    }

    @Override
    public JobResult execute(JobRun run) {
        if (!busy.compareAndSet(false, true)) {
            return JobResult.fail("Worker busy");
        }
        try {
            Future<JobResult> future = executor.submit(work(run));
            try {
                return future.get(run.getTimeoutMs(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                future.cancel(true);
                return JobResult.timedOut("Attempt timed out after " + run.getTimeoutMs() + "ms");
            } catch (Exception e) {
                return JobResult.fail("Transient error occurred in processing");
            }
        } finally {
            busy.set(false);
        }
    }

    private Callable<JobResult> work(JobRun run) {
        return () -> {
            JsonNode payload = objectMapper.readTree(run.getPayloadJson());
            long durationMs = payload.path("durationMs").asLong(500);
            boolean forceFail = payload.path("forceFail").asBoolean(false);
            int failUntilAttempt = payload.path("failUntilAttempt").asInt(0);
            String message = payload.path("message").asText("ok");

            long slept = 0;
            while (slept < durationMs) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("cancelled");
                }
                long slice = Math.min(50, durationMs - slept);
                Thread.sleep(slice);
                slept += slice;
            }

            int attempt = run.getRetryCount() + 1;
            if (forceFail || (failUntilAttempt > 0 && attempt <= failUntilAttempt)) {
                return JobResult.fail("Transient error occurred in processing");
            }
            return JobResult.ok(message);
        };
    }
}
