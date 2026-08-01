package com.sample.jobqueue.api.dto;

import com.sample.jobqueue.job.Priority;
import com.sample.jobqueue.job.ScheduleType;

import java.time.Instant;
import java.util.Map;

public record JobSubmitRequest(
        String name,
        Priority priority,
        ScheduleType scheduleType,
        String cronExpression,
        Instant scheduleStartAt,
        Instant scheduleEndAt,
        Integer maxRuns,
        Instant scheduledAt,
        String workerId,
        Integer maxRetries,
        Long timeoutMs,
        Long queueWaitTimeoutMs,
        String idempotencyKey,
        Map<String, Object> payload
) {
}
