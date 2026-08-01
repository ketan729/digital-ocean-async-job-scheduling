package com.sample.jobqueue.service;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Optional;

@Component
public class CronSupport {

    public CronExpression parse(String expression) {
        try {
            return CronExpression.parse(expression);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid cron expression: " + expression);
        }
    }

    public Optional<Instant> nextFire(String expression, Instant fromInclusiveLowerBound) {
        CronExpression cron = parse(expression);
        ZonedDateTime from = fromInclusiveLowerBound.atZone(ZoneOffset.UTC);
        // Spring CronExpression.next expects exclusive base; subtract 1ns then next from slightly before
        ZonedDateTime next = cron.next(from.minusNanos(1));
        return Optional.ofNullable(next).map(ZonedDateTime::toInstant);
    }

    public Optional<Instant> nextFireAfter(String expression, Instant afterExclusive) {
        CronExpression cron = parse(expression);
        ZonedDateTime next = cron.next(afterExclusive.atZone(ZoneOffset.UTC));
        return Optional.ofNullable(next).map(ZonedDateTime::toInstant);
    }

    public int countFires(String expression, Instant start, Instant end, int stopAfter) {
        if (end.isBefore(start) || end.equals(start)) {
            return 0;
        }
        int count = 0;
        Instant cursor = start;
        Optional<Instant> next = nextFire(expression, cursor);
        while (next.isPresent() && !next.get().isAfter(end)) {
            count++;
            if (count > stopAfter) {
                return count;
            }
            next = nextFireAfter(expression, next.get());
        }
        return count;
    }
}
