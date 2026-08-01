package com.sample.jobqueue.dispatch;

import com.sample.jobqueue.config.AppProperties;
import com.sample.jobqueue.job.DefinitionStatus;
import com.sample.jobqueue.job.JobDefinition;
import com.sample.jobqueue.job.JobDefinitionRepository;
import com.sample.jobqueue.job.JobRun;
import com.sample.jobqueue.job.JobRunRepository;
import com.sample.jobqueue.job.Priority;
import com.sample.jobqueue.job.RunStatus;
import com.sample.jobqueue.queue.QueueManager;
import com.sample.jobqueue.queue.ReadyQueueItem;
import com.sample.jobqueue.service.JobLogService;
import com.sample.jobqueue.service.JobService;
import com.sample.jobqueue.service.RetryBackoff;
import com.sample.jobqueue.worker.JobResult;
import com.sample.jobqueue.worker.Worker;
import com.sample.jobqueue.worker.WorkerFactory;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

@Component
@ConditionalOnProperty(name = "app.dispatcher.enabled", havingValue = "true", matchIfMissing = true)
public class Dispatcher {

    private static final Logger log = LoggerFactory.getLogger(Dispatcher.class);

    private final JobDefinitionRepository definitionRepository;
    private final JobRunRepository runRepository;
    private final JobService jobService;
    private final JobLogService logService;
    private final QueueManager queueManager;
    private final WorkerFactory workerFactory;
    private final AppProperties appProperties;
    private final TransactionTemplate transactionTemplate;
    private final Map<UUID, ReentrantLock> runLocks = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> lastTickAt = new AtomicReference<>();
    private final AtomicLong tickCount = new AtomicLong();
    private final ExecutorService executionPool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "job-exec");
        t.setDaemon(true);
        return t;
    });

    public Dispatcher(JobDefinitionRepository definitionRepository,
                      JobRunRepository runRepository,
                      JobService jobService,
                      JobLogService logService,
                      QueueManager queueManager,
                      WorkerFactory workerFactory,
                      AppProperties appProperties,
                      TransactionTemplate transactionTemplate) {
        this.definitionRepository = definitionRepository;
        this.runRepository = runRepository;
        this.jobService = jobService;
        this.logService = logService;
        this.queueManager = queueManager;
        this.workerFactory = workerFactory;
        this.appProperties = appProperties;
        this.transactionTemplate = transactionTemplate;
    }

    @PostConstruct
    void started() {
        log.info("Dispatcher enabled with workers={}", appProperties.workerIds());
    }

    @Scheduled(fixedDelayString = "${app.dispatch-interval-ms:250}")
    public void tick() {
        Instant now = Instant.now();
        lastTickAt.set(now);
        tickCount.incrementAndGet();
        safe("materialize", () -> tickMaterialize(now));
        safe("promoteRetries", () -> tickPromoteRetries(now));
        safe("reconcileQueued", () -> tickReconcileQueued(now));
        safe("expireQueueWait", () -> tickExpireQueueWait(now));
        safe("reapLeases", () -> tickReapLeases(now));
        safe("dispatch", () -> tickDispatch(now));
    }

    public Instant getLastTickAt() {
        return lastTickAt.get();
    }

    public long getTickCount() {
        return tickCount.get();
    }

    private void safe(String phase, Runnable action) {
        try {
            action.run();
        } catch (Exception e) {
            log.warn("Dispatcher phase '{}' failed: {}", phase, e.toString());
        }
    }

    private void tickMaterialize(Instant now) {
        List<JobDefinition> due = definitionRepository.findDueDefinitions(
                now, PageRequest.of(0, appProperties.getMaterializeBatchSize()));
        for (JobDefinition def : due) {
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    JobDefinition locked = definitionRepository.findById(def.getId()).orElse(null);
                    if (locked == null || locked.getStatus() != DefinitionStatus.ACTIVE) {
                        return;
                    }
                    int produced = 0;
                    while (locked.getStatus() == DefinitionStatus.ACTIVE
                            && locked.getNextFireAt() != null
                            && !locked.getNextFireAt().isAfter(now)
                            && produced < 5) {
                        JobRun created = jobService.materializeRun(locked, locked.getNextFireAt());
                        if (created == null) {
                            break;
                        }
                        produced++;
                        locked = definitionRepository.findById(def.getId()).orElse(null);
                        if (locked == null) {
                            break;
                        }
                    }
                });
            } catch (Exception e) {
                log.warn("Materialize failed for definition {}: {}", def.getId(), e.getMessage());
            }
        }
    }

    private void tickPromoteRetries(Instant now) {
        List<JobRun> pending = runRepository.findRunnablePending(
                now, PageRequest.of(0, appProperties.getMaterializeBatchSize()));
        for (JobRun run : pending) {
            transactionTemplate.executeWithoutResult(status -> {
                JobRun current = runRepository.findById(run.getId()).orElse(null);
                if (current == null) {
                    return;
                }
                if (current.getStatus() != RunStatus.PENDING && current.getStatus() != RunStatus.RETRYING) {
                    return;
                }
                if (current.getNextRunnableAt().isAfter(Instant.now())) {
                    return;
                }
                current.setStatus(RunStatus.QUEUED);
                current.setEnqueuedAt(Instant.now());
                current.setUpdatedAt(Instant.now());
                runRepository.save(current);
                queueManager.enqueueReady(current);
            });
        }
    }

    /**
     * Safety net: DB is source of truth. Re-enqueue any QUEUED runs missing from the in-memory ready lane.
     */
    private void tickReconcileQueued(Instant now) {
        List<JobRun> queued = runRepository.findQueuedReady(
                now, PageRequest.of(0, appProperties.getMaterializeBatchSize()));
        for (JobRun run : queued) {
            queueManager.enqueueReady(run);
        }
    }

    private void tickExpireQueueWait(Instant now) {
        for (Priority priority : Priority.values()) {
            List<ReadyQueueItem> batch = queueManager.peekReadyBatch(priority, appProperties.getReadyPeekSize());
            for (ReadyQueueItem item : batch) {
                JobRun run = runRepository.findById(item.getRunId()).orElse(null);
                if (run == null) {
                    queueManager.removeFromReady(item.getRunId(), priority);
                    continue;
                }
                Instant enqueuedAt = run.getEnqueuedAt() != null ? run.getEnqueuedAt() : run.getCreatedAt();
                if (enqueuedAt.plusMillis(run.getQueueWaitTimeoutMs()).isBefore(now)
                        && (run.getStatus() == RunStatus.QUEUED || run.getStatus() == RunStatus.RETRYING || run.getStatus() == RunStatus.PENDING)) {
                    transactionTemplate.executeWithoutResult(status -> {
                        JobRun current = runRepository.findById(run.getId()).orElse(null);
                        if (current == null || current.getStatus() == RunStatus.RUNNING || current.getStatus() == RunStatus.SUCCEEDED) {
                            return;
                        }
                        current.setStatus(RunStatus.DLQ);
                        current.setCurrentError("no time to process");
                        current.setEndedAt(Instant.now());
                        current.setUpdatedAt(Instant.now());
                        current.setLockedBy(null);
                        current.setLeaseUntil(null);
                        runRepository.save(current);
                        queueManager.moveToDlq(current.getId(), current.getPriority(), "no time to process");
                        logService.log(current, "ERROR", "no time to process", null);
                    });
                }
            }
        }
    }

    private void tickReapLeases(Instant now) {
        List<JobRun> expired = runRepository.findExpiredLeases(now, PageRequest.of(0, appProperties.getMaterializeBatchSize()));
        for (JobRun run : expired) {
            handleFailure(run.getId(), run.getLockedBy(), JobResult.fail("Transient error occurred in processing"), true);
        }
    }

    private void tickDispatch(Instant now) {
        List<Worker> idleWorkers = workerFactory.getIdleWorkers();
        if (idleWorkers.isEmpty()) {
            return;
        }

        for (Worker worker : idleWorkers) {
            Optional<ReadyQueueItem> candidate = findCandidate(worker.getId());
            if (candidate.isEmpty()) {
                continue;
            }
            ReadyQueueItem item = candidate.get();
            ReentrantLock lock = runLocks.computeIfAbsent(item.getRunId(), id -> new ReentrantLock());
            if (!lock.tryLock()) {
                continue;
            }
            boolean started = false;
            try {
                JobRun claimed = claim(item.getRunId(), worker.getId(), now);
                if (claimed == null) {
                    continue;
                }
                queueManager.removeFromReady(claimed.getId(), claimed.getPriority());
                started = true;
                final String workerId = worker.getId();
                executionPool.submit(() -> {
                    try {
                        Worker execWorker = workerFactory.getWorker(workerId).orElse(null);
                        if (execWorker == null) {
                            handleFailure(claimed.getId(), workerId,
                                    JobResult.fail("Transient error occurred in processing"), false);
                            return;
                        }
                        logService.log(claimed, "INFO", "Claimed by worker " + workerId, workerId);
                        JobResult result = execWorker.execute(claimed);
                        if (result.success()) {
                            handleSuccess(claimed.getId(), workerId, result);
                        } else {
                            handleFailure(claimed.getId(), workerId, result, false);
                        }
                    } catch (Exception e) {
                        log.warn("Execution failed for run {}: {}", claimed.getId(), e.toString());
                        handleFailure(claimed.getId(), workerId,
                                JobResult.fail("Transient error occurred in processing"), false);
                    } finally {
                        lock.unlock();
                        runLocks.remove(item.getRunId(), lock);
                    }
                });
            } finally {
                if (!started) {
                    lock.unlock();
                }
            }
        }
    }

    private Optional<ReadyQueueItem> findCandidate(String workerId) {
        for (Priority priority : Priority.values()) {
            List<ReadyQueueItem> batch = queueManager.peekReadyBatch(priority, appProperties.getReadyPeekSize());
            for (ReadyQueueItem item : batch) {
                if (item.getWorkerId() == null || item.getWorkerId().equals(workerId)) {
                    return Optional.of(item);
                }
            }
        }
        return Optional.empty();
    }

    private JobRun claim(UUID runId, String workerId, Instant now) {
        return transactionTemplate.execute(status -> {
            JobRun run = runRepository.findById(runId).orElse(null);
            if (run == null) {
                return null;
            }
            Instant leaseUntil = now.plusMillis(Math.max(run.getTimeoutMs(), 1000) + 2_000);
            int updated = runRepository.claimRun(runId, run.getVersion(), workerId, now, leaseUntil);
            if (updated != 1) {
                log.debug("Claim lost for run {} version {}", runId, run.getVersion());
                return null;
            }
            return runRepository.findById(runId).orElse(null);
        });
    }

    private void handleSuccess(UUID runId, String workerId, JobResult result) {
        transactionTemplate.executeWithoutResult(status -> {
            JobRun run = runRepository.findById(runId).orElse(null);
            if (run == null || run.getStatus() != RunStatus.RUNNING || !workerId.equals(run.getLockedBy())) {
                return;
            }
            Instant now = Instant.now();
            run.setStatus(RunStatus.SUCCEEDED);
            run.setEndedAt(now);
            run.setUpdatedAt(now);
            run.setCurrentError(null);
            run.setLockedBy(null);
            run.setLeaseUntil(null);
            runRepository.save(run);
            logService.log(run, "INFO", "Succeeded: " + result.message(), workerId);
        });
    }

    private void handleFailure(UUID runId, String workerId, JobResult result, boolean leaseReap) {
        transactionTemplate.executeWithoutResult(status -> {
            JobRun run = runRepository.findById(runId).orElse(null);
            if (run == null) {
                return;
            }
            if (run.getStatus() != RunStatus.RUNNING) {
                return;
            }
            if (workerId != null && run.getLockedBy() != null && !workerId.equals(run.getLockedBy()) && !leaseReap) {
                return;
            }

            Instant now = Instant.now();
            String error = result.message() != null ? result.message() : "Transient error occurred in processing";
            run.setErrorCount(run.getErrorCount() + 1);
            run.setCurrentError(error);
            run.setLockedBy(null);
            run.setLeaseUntil(null);

            if (run.getRetryCount() < run.getMaxRetries()) {
                run.setRetryCount(run.getRetryCount() + 1);
                run.setStatus(RunStatus.RETRYING);
                Instant nextAt = RetryBackoff.nextAttemptAt(now, run.getRetryCount() - 1);
                run.setNextRunnableAt(nextAt);
                run.setUpdatedAt(now);
                runRepository.save(run);
                logService.log(run, "ERROR", error + " — retry scheduled at " + nextAt, workerId);
                queueManager.enqueueReady(run);
            } else {
                run.setStatus(RunStatus.FAILED);
                run.setEndedAt(now);
                run.setUpdatedAt(now);
                runRepository.save(run);
                logService.log(run, "ERROR", error + " — retries exhausted", workerId);
            }
        });
    }
}
