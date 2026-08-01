package com.sample.jobqueue.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sample.jobqueue.api.dto.DefinitionResponse;
import com.sample.jobqueue.api.dto.JobSubmitRequest;
import com.sample.jobqueue.api.dto.JobSubmitResponse;
import com.sample.jobqueue.api.dto.LogEntryResponse;
import com.sample.jobqueue.api.dto.LogsResponse;
import com.sample.jobqueue.api.dto.QueueRemoveRequest;
import com.sample.jobqueue.api.dto.QueueRemoveResponse;
import com.sample.jobqueue.api.dto.QueuesResponse;
import com.sample.jobqueue.api.dto.RunResponse;
import com.sample.jobqueue.api.dto.RunSummaryResponse;
import com.sample.jobqueue.config.AppProperties;
import com.sample.jobqueue.job.DefinitionStatus;
import com.sample.jobqueue.job.JobDefinition;
import com.sample.jobqueue.job.JobDefinitionRepository;
import com.sample.jobqueue.job.JobLog;
import com.sample.jobqueue.job.JobLogRepository;
import com.sample.jobqueue.job.JobRun;
import com.sample.jobqueue.job.JobRunRepository;
import com.sample.jobqueue.job.Priority;
import com.sample.jobqueue.job.RunStatus;
import com.sample.jobqueue.job.ScheduleType;
import com.sample.jobqueue.queue.QueueManager;
import com.sample.jobqueue.worker.WorkerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class JobService {

    private final JobDefinitionRepository definitionRepository;
    private final JobRunRepository runRepository;
    private final JobLogRepository logRepository;
    private final JobLogService logService;
    private final QueueManager queueManager;
    private final WorkerFactory workerFactory;
    private final CronSupport cronSupport;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public JobService(JobDefinitionRepository definitionRepository,
                      JobRunRepository runRepository,
                      JobLogRepository logRepository,
                      JobLogService logService,
                      QueueManager queueManager,
                      WorkerFactory workerFactory,
                      CronSupport cronSupport,
                      AppProperties appProperties,
                      ObjectMapper objectMapper) {
        this.definitionRepository = definitionRepository;
        this.runRepository = runRepository;
        this.logRepository = logRepository;
        this.logService = logService;
        this.queueManager = queueManager;
        this.workerFactory = workerFactory;
        this.cronSupport = cronSupport;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public JobSubmitResponse submit(JobSubmitRequest request) {
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            Optional<JobDefinition> existing = definitionRepository.findByIdempotencyKey(request.idempotencyKey());
            if (existing.isPresent()) {
                JobDefinition def = existing.get();
                return toSubmitResponse(def, latestRunId(def.getId()).orElse(null));
            }
        }

        validateSubmit(request);
        Instant now = Instant.now();
        JobDefinition def = new JobDefinition();
        def.setId(UUID.randomUUID());
        def.setName(request.name());
        def.setPriority(request.priority());
        def.setScheduleType(request.scheduleType());
        def.setWorkerId(blankToNull(request.workerId()));
        def.setMaxRetries(request.maxRetries() != null ? request.maxRetries() : 3);
        def.setTimeoutMs(request.timeoutMs() != null ? request.timeoutMs() : 5000L);
        def.setQueueWaitTimeoutMs(request.queueWaitTimeoutMs() != null ? request.queueWaitTimeoutMs() : 60_000L);
        def.setPayloadJson(toJson(request.payload() != null ? request.payload() : Map.of("durationMs", 500)));
        def.setIdempotencyKey(blankToNull(request.idempotencyKey()));
        def.setCreatedAt(now);
        def.setUpdatedAt(now);
        def.setRunCount(0);

        int maxRuns = resolveMaxRuns(request);
        def.setMaxRuns(maxRuns);

        UUID immediateRunId = null;

        switch (request.scheduleType()) {
            case ONCE -> {
                def.setMaxRuns(1);
                def.setScheduleEndAt(now);
                def.setNextFireAt(now);
                def.setStatus(DefinitionStatus.ACTIVE);
            }
            case SCHEDULED -> {
                Instant scheduledAt = request.scheduledAt();
                if (scheduledAt == null) {
                    throw badRequest("scheduledAt is required for SCHEDULED");
                }
                if (scheduledAt.isBefore(now.minusSeconds(1))) {
                    throw badRequest("scheduledAt must be in the future");
                }
                def.setScheduleStartAt(scheduledAt);
                def.setScheduleEndAt(scheduledAt);
                def.setNextFireAt(scheduledAt);
                def.setMaxRuns(1);
                def.setStatus(DefinitionStatus.ACTIVE);
            }
            case CRON -> {
                if (request.cronExpression() == null || request.cronExpression().isBlank()) {
                    throw badRequest("cronExpression is required for CRON");
                }
                if (request.scheduleEndAt() == null) {
                    throw badRequest("scheduleEndAt is required for CRON");
                }
                cronSupport.parse(request.cronExpression());
                Instant start = request.scheduleStartAt() != null ? request.scheduleStartAt() : now;
                Instant end = request.scheduleEndAt();
                if (!end.isAfter(start)) {
                    throw badRequest("scheduleEndAt must be after scheduleStartAt/now");
                }
                def.setCronExpression(request.cronExpression());
                def.setScheduleStartAt(start);
                def.setScheduleEndAt(end);
                Instant first = cronSupport.nextFire(request.cronExpression(), start)
                        .orElseThrow(() -> badRequest("cron expression produces no fire times"));
                if (first.isAfter(end)) {
                    throw badRequest("first cron fire is after scheduleEndAt");
                }
                int estimated = cronSupport.countFires(request.cronExpression(), start, end, maxRuns);
                if (estimated > maxRuns) {
                    throw badRequest("Estimated fires (" + estimated + ") exceed maxRuns (" + maxRuns + ")");
                }
                def.setNextFireAt(first);
                def.setStatus(DefinitionStatus.ACTIVE);
            }
            default -> throw badRequest("Unsupported scheduleType");
        }

        definitionRepository.save(def);

        if (def.getNextFireAt() != null && !def.getNextFireAt().isAfter(now)) {
            JobRun run = materializeRun(def, now);
            immediateRunId = run.getId();
        }

        return toSubmitResponse(def, immediateRunId);
    }

    @Transactional
    public JobRun materializeRun(JobDefinition def, Instant fireAt) {
        if (def.getStatus() != DefinitionStatus.ACTIVE) {
            return null;
        }
        if (def.getRunCount() >= def.getMaxRuns()) {
            completeDefinition(def, fireAt);
            return null;
        }
        if (def.getScheduleEndAt() != null && fireAt.isAfter(def.getScheduleEndAt())) {
            completeDefinition(def, fireAt);
            return null;
        }

        JobRun run = new JobRun();
        run.setId(UUID.randomUUID());
        run.setDefinitionId(def.getId());
        run.setFireIndex(def.getRunCount() + 1);
        run.setPriority(def.getPriority());
        run.setStatus(RunStatus.QUEUED);
        run.setWorkerId(def.getWorkerId());
        run.setEnqueuedAt(fireAt);
        run.setNextRunnableAt(fireAt);
        run.setRetryCount(0);
        run.setErrorCount(0);
        run.setMaxRetries(def.getMaxRetries());
        run.setTimeoutMs(def.getTimeoutMs());
        run.setQueueWaitTimeoutMs(def.getQueueWaitTimeoutMs());
        run.setCreatedAt(fireAt);
        run.setUpdatedAt(fireAt);
        run.setPayloadJson(def.getPayloadJson());
        runRepository.save(run);

        def.setRunCount(def.getRunCount() + 1);
        def.setLastFireAt(fireAt);
        def.setUpdatedAt(fireAt);

        advanceSchedule(def, fireAt);
        definitionRepository.save(def);

        queueManager.enqueueReady(run);
        logService.log(run, "INFO", "Run materialized and queued", null);
        return run;
    }

    private void advanceSchedule(JobDefinition def, Instant fireAt) {
        if (def.getScheduleType() == ScheduleType.ONCE || def.getScheduleType() == ScheduleType.SCHEDULED) {
            def.setNextFireAt(null);
            def.setStatus(DefinitionStatus.COMPLETED);
            return;
        }
        if (def.getRunCount() >= def.getMaxRuns()) {
            completeDefinition(def, fireAt);
            return;
        }
        Optional<Instant> next = cronSupport.nextFireAfter(def.getCronExpression(), fireAt);
        if (next.isEmpty() || next.get().isAfter(def.getScheduleEndAt())) {
            completeDefinition(def, fireAt);
            return;
        }
        def.setNextFireAt(next.get());
    }

    private void completeDefinition(JobDefinition def, Instant at) {
        def.setStatus(DefinitionStatus.COMPLETED);
        def.setNextFireAt(null);
        def.setUpdatedAt(at);
    }

    @Transactional(readOnly = true)
    public RunResponse getRun(UUID runId) {
        JobRun run = runRepository.findById(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found"));
        return toRunResponse(run);
    }

    @Transactional(readOnly = true)
    public DefinitionResponse getDefinition(UUID definitionId) {
        JobDefinition def = definitionRepository.findById(definitionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Definition not found"));
        Optional<UUID> latest = latestRunId(definitionId);
        return toDefinitionResponse(def, latest.orElse(null));
    }

    @Transactional(readOnly = true)
    public List<RunSummaryResponse> listRuns(UUID definitionId, int limit) {
        if (!definitionRepository.existsById(definitionId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Definition not found");
        }
        return runRepository.findByDefinitionIdOrderByFireIndexAsc(definitionId, PageRequest.of(0, Math.min(limit, 200)))
                .stream()
                .map(r -> new RunSummaryResponse(
                        r.getId(),
                        r.getFireIndex(),
                        r.getStatus().name(),
                        r.getStartedAt(),
                        r.getEndedAt(),
                        r.getCurrentError()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public LogsResponse getRunLogs(UUID runId) {
        JobRun run = runRepository.findById(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found"));
        List<LogEntryResponse> logs = logRepository.findByRunIdOrderByAtAsc(runId).stream()
                .map(this::toLogEntry)
                .toList();
        return new LogsResponse(runId, run.getDefinitionId(), logs);
    }

    @Transactional(readOnly = true)
    public LogsResponse getDefinitionLogs(UUID definitionId, UUID runId, int limit) {
        if (!definitionRepository.existsById(definitionId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Definition not found");
        }
        List<JobLog> logs;
        PageRequest page = PageRequest.of(0, Math.min(limit, 500));
        if (runId != null) {
            logs = logRepository.findByDefinitionIdAndRunIdOrderByAtAsc(definitionId, runId, page);
        } else {
            logs = logRepository.findByDefinitionIdOrderByAtAsc(definitionId, page);
        }
        Map<UUID, Integer> fireIndexByRun = new LinkedHashMap<>();
        runRepository.findByDefinitionIdOrderByFireIndexAsc(definitionId, PageRequest.of(0, 500))
                .forEach(r -> fireIndexByRun.put(r.getId(), r.getFireIndex()));

        List<LogEntryResponse> entries = logs.stream()
                .map(l -> new LogEntryResponse(
                        l.getId(),
                        l.getRunId(),
                        fireIndexByRun.get(l.getRunId()),
                        l.getAt(),
                        l.getLevel(),
                        l.getAttempt(),
                        l.getWorkerId(),
                        l.getMessage()
                ))
                .toList();
        return new LogsResponse(runId, definitionId, entries);
    }

    @Transactional(readOnly = true)
    public QueuesResponse getQueues() {
        List<QueuesResponse.QueueView> queues = queueManager.snapshot().stream()
                .map(s -> new QueuesResponse.QueueView(
                        s.name(),
                        s.depth(),
                        s.jobs().stream()
                                .map(j -> new QueuesResponse.QueueJobView(
                                        j.jobId(),
                                        j.nextRunnableAt(),
                                        j.workerId(),
                                        j.currentError()
                                ))
                                .toList()
                ))
                .toList();
        List<QueuesResponse.WorkerView> workers = workerFactory.allWorkers().stream()
                .map(w -> new QueuesResponse.WorkerView(w.id(), w.idle()))
                .toList();
        return new QueuesResponse(queues, workers);
    }

    @Transactional
    public QueueRemoveResponse removeFromQueue(String queueName, QueueRemoveRequest request) {
        List<UUID> removed = new ArrayList<>();
        List<QueueRemoveResponse.Skipped> skipped = new ArrayList<>();
        Priority priority;
        try {
            priority = Priority.fromQueueName(queueName);
        } catch (Exception e) {
            throw badRequest("Unknown queue: " + queueName);
        }
        boolean isDlq = Priority.isDlq(queueName);

        for (UUID jobId : request.jobIds()) {
            Optional<JobRun> runOpt = runRepository.findById(jobId);
            if (runOpt.isEmpty()) {
                skipped.add(new QueueRemoveResponse.Skipped(jobId, "NOT_FOUND"));
                continue;
            }
            JobRun run = runOpt.get();
            if (run.getStatus() == RunStatus.RUNNING) {
                skipped.add(new QueueRemoveResponse.Skipped(jobId, "RUNNING"));
                continue;
            }
            if (run.getPriority() != priority) {
                skipped.add(new QueueRemoveResponse.Skipped(jobId, "WRONG_PRIORITY"));
                continue;
            }
            Optional<QueueManager.RemovalResult> result = queueManager.removeByQueueName(queueName, jobId);
            if (result.isPresent() && result.get().removed()) {
                run.setStatus(RunStatus.CANCELLED);
                run.setEndedAt(Instant.now());
                run.setUpdatedAt(Instant.now());
                run.setCurrentError(isDlq ? "Removed from DLQ" : "Removed from queue");
                runRepository.save(run);
                logService.log(run, "INFO", run.getCurrentError(), null);
                removed.add(jobId);
            } else {
                skipped.add(new QueueRemoveResponse.Skipped(jobId, result.map(QueueManager.RemovalResult::reason).orElse("NOT_IN_QUEUE")));
            }
        }
        return new QueueRemoveResponse(removed, skipped);
    }

    private void validateSubmit(JobSubmitRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            throw badRequest("name is required");
        }
        if (request.priority() == null) {
            throw badRequest("priority is required");
        }
        if (request.scheduleType() == null) {
            throw badRequest("scheduleType is required");
        }
        if (request.workerId() != null && !request.workerId().isBlank() && !workerFactory.exists(request.workerId())) {
            throw badRequest("Unknown workerId: " + request.workerId());
        }
    }

    private int resolveMaxRuns(JobSubmitRequest request) {
        int maxRuns = request.maxRuns() != null ? request.maxRuns() : appProperties.getDefaultMaxRuns();
        if (maxRuns < 1) {
            throw badRequest("maxRuns must be >= 1");
        }
        if (maxRuns > appProperties.getAbsoluteMaxRuns()) {
            throw badRequest("maxRuns exceeds server max of " + appProperties.getAbsoluteMaxRuns());
        }
        return maxRuns;
    }

    private Optional<UUID> latestRunId(UUID definitionId) {
        return runRepository.findByDefinitionIdOrderByFireIndexAsc(definitionId, PageRequest.of(0, 500))
                .stream()
                .reduce((a, b) -> b)
                .map(JobRun::getId);
    }

    private JobSubmitResponse toSubmitResponse(JobDefinition def, UUID runId) {
        String runStatus = null;
        if (runId != null) {
            runStatus = runRepository.findById(runId).map(r -> r.getStatus().name()).orElse(null);
        }
        return new JobSubmitResponse(
                def.getId(),
                def.getId(),
                runId,
                def.getStatus().name(),
                runStatus,
                def.getPriority().name(),
                def.getScheduleType().name(),
                def.getNextFireAt(),
                def.getScheduleEndAt(),
                def.getMaxRuns(),
                def.getRunCount(),
                def.getCreatedAt()
        );
    }

    private DefinitionResponse toDefinitionResponse(JobDefinition def, UUID latestRunId) {
        return new DefinitionResponse(
                def.getId(),
                def.getName(),
                def.getStatus().name(),
                def.getPriority().name(),
                def.getScheduleType().name(),
                def.getCronExpression(),
                def.getScheduleStartAt(),
                def.getScheduleEndAt(),
                def.getNextFireAt(),
                def.getLastFireAt(),
                def.getMaxRuns(),
                def.getRunCount(),
                def.getWorkerId(),
                def.getMaxRetries(),
                def.getTimeoutMs(),
                def.getQueueWaitTimeoutMs(),
                latestRunId,
                def.getCreatedAt(),
                def.getUpdatedAt()
        );
    }

    private RunResponse toRunResponse(JobRun run) {
        Object payload;
        try {
            payload = objectMapper.readValue(run.getPayloadJson(), Object.class);
        } catch (JsonProcessingException e) {
            payload = run.getPayloadJson();
        }
        return new RunResponse(
                run.getId(),
                run.getDefinitionId(),
                run.getFireIndex(),
                run.getStatus().name(),
                run.getPriority().name(),
                run.getWorkerId(),
                run.getLockedBy(),
                run.getLeaseUntil(),
                run.getMaxRetries(),
                run.getRetryCount(),
                run.getErrorCount(),
                run.getCurrentError(),
                run.getTimeoutMs(),
                run.getQueueWaitTimeoutMs(),
                run.getNextRunnableAt(),
                run.getStartedAt(),
                run.getEndedAt(),
                run.getCreatedAt(),
                run.getUpdatedAt(),
                payload
        );
    }

    private LogEntryResponse toLogEntry(JobLog log) {
        return new LogEntryResponse(
                log.getId(),
                log.getRunId(),
                null,
                log.getAt(),
                log.getLevel(),
                log.getAttempt(),
                log.getWorkerId(),
                log.getMessage()
        );
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw badRequest("Invalid payload");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
