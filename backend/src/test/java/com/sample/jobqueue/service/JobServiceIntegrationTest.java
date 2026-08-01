package com.sample.jobqueue.service;

import com.sample.jobqueue.api.dto.JobSubmitRequest;
import com.sample.jobqueue.api.dto.JobSubmitResponse;
import com.sample.jobqueue.job.Priority;
import com.sample.jobqueue.job.ScheduleType;
import com.sample.jobqueue.queue.QueueManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class JobServiceIntegrationTest {

    @Autowired
    private JobService jobService;

    @Autowired
    private QueueManager queueManager;

    @Test
    void submitOnce_enqueuesRunAndReturnsIds() {
        JobSubmitResponse response = jobService.submit(new JobSubmitRequest(
                "once-job",
                Priority.P1,
                ScheduleType.ONCE,
                null,
                null,
                null,
                null,
                null,
                null,
                2,
                1000L,
                60_000L,
                "once-key-" + Instant.now().toEpochMilli(),
                Map.of("durationMs", 10)
        ));

        assertNotNull(response.definitionId());
        assertNotNull(response.runId());
        assertEquals("COMPLETED", response.status());
        assertEquals("QUEUED", response.runStatus());
        assertEquals(1, queueManager.peekReadyBatch(Priority.P1, 50).stream()
                .filter(i -> i.getRunId().equals(response.runId()))
                .count());
    }

    @Test
    void submit_isIdempotentForSameKey() {
        String key = "idem-" + Instant.now().toEpochMilli();
        JobSubmitRequest request = new JobSubmitRequest(
                "idem-job",
                Priority.P2,
                ScheduleType.ONCE,
                null, null, null, null, null, null,
                1, 1000L, 60_000L, key,
                Map.of("durationMs", 5)
        );
        JobSubmitResponse first = jobService.submit(request);
        JobSubmitResponse second = jobService.submit(request);
        assertEquals(first.definitionId(), second.definitionId());
        assertEquals(first.runId(), second.runId());
    }

    @Test
    void submitCron_requiresEndAndRejectsTooManyFires() {
        Instant start = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        Instant end = start.plus(2, ChronoUnit.HOURS);

        assertThrows(ResponseStatusException.class, () -> jobService.submit(new JobSubmitRequest(
                "cron-no-end",
                Priority.P3,
                ScheduleType.CRON,
                "0 0/1 * * * *",
                start,
                null,
                10,
                null,
                null,
                1,
                1000L,
                60_000L,
                null,
                Map.of("durationMs", 5)
        )));

        ResponseStatusException tooMany = assertThrows(ResponseStatusException.class, () -> jobService.submit(
                new JobSubmitRequest(
                        "cron-too-many",
                        Priority.P3,
                        ScheduleType.CRON,
                        "0 0/1 * * * *",
                        start,
                        end,
                        2,
                        null,
                        null,
                        1,
                        1000L,
                        60_000L,
                        null,
                        Map.of("durationMs", 5)
                )));
        assertTrue(tooMany.getReason().contains("maxRuns"));
    }

    @Test
    void submitCron_withinBounds_createsActiveDefinition() {
        Instant start = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES);
        Instant end = start.plus(10, ChronoUnit.MINUTES);

        JobSubmitResponse response = jobService.submit(new JobSubmitRequest(
                "cron-ok",
                Priority.P1,
                ScheduleType.CRON,
                "0 0/5 * * * *",
                start,
                end,
                5,
                null,
                "w1",
                2,
                1000L,
                60_000L,
                "cron-" + Instant.now().toEpochMilli(),
                Map.of("durationMs", 5)
        ));

        assertEquals("ACTIVE", response.status());
        assertNotNull(response.nextFireAt());
        assertEquals(end, response.scheduleEndAt());
        var definition = jobService.getDefinition(response.definitionId());
        assertEquals("w1", definition.workerId());
        assertEquals(5, definition.maxRuns());
    }
}
