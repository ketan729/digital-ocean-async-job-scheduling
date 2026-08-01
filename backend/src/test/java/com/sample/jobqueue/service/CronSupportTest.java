package com.sample.jobqueue.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CronSupportTest {

    private final CronSupport cronSupport = new CronSupport();

    @Test
    void parse_rejectsInvalidExpression() {
        assertThrows(IllegalArgumentException.class, () -> cronSupport.parse("not-a-cron"));
    }

    @Test
    void nextFire_returnsUpcomingInstant() {
        Instant start = Instant.parse("2026-08-01T10:00:00Z");
        Instant next = cronSupport.nextFire("0 0/5 * * * *", start).orElseThrow();
        assertEquals(Instant.parse("2026-08-01T10:00:00Z"), next);
    }

    @Test
    void nextFireAfter_skipsCurrentFire() {
        Instant fire = Instant.parse("2026-08-01T10:00:00Z");
        Instant next = cronSupport.nextFireAfter("0 0/5 * * * *", fire).orElseThrow();
        assertEquals(Instant.parse("2026-08-01T10:05:00Z"), next);
    }

    @Test
    void countFires_respectsWindowAndStopAfter() {
        Instant start = Instant.parse("2026-08-01T10:00:00Z");
        Instant end = Instant.parse("2026-08-01T10:20:00Z");
        int count = cronSupport.countFires("0 0/5 * * * *", start, end, 100);
        assertEquals(5, count); // 10:00, 10:05, 10:10, 10:15, 10:20

        int capped = cronSupport.countFires("0 0/5 * * * *", start, end, 2);
        assertTrue(capped > 2);
    }
}
