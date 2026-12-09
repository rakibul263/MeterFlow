package com.meterflow.payments.domain;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * Computes exact UTC retry timestamps for the FR8 Day 1, Day 3, and Day 7 retry policy.
 */
@Component
public class DunningSchedulePolicy {

    public static final List<Integer> DEFAULT_RETRY_OFFSET_DAYS = List.of(1, 3, 7);

    public List<ScheduledRetrySpec> buildSchedule(Instant failedAt, List<Integer> configuredOffsetDays) {
        Objects.requireNonNull(failedAt, "failedAt must not be null");
        List<Integer> offsets = normalizeOffsets(configuredOffsetDays);
        return offsets.stream()
                .map(days -> new ScheduledRetrySpec(days, failedAt.plus(days.longValue(), ChronoUnit.DAYS)))
                .toList();
    }

    public List<Integer> normalizeOffsets(List<Integer> configuredOffsetDays) {
        List<Integer> source = (configuredOffsetDays == null || configuredOffsetDays.isEmpty())
                ? DEFAULT_RETRY_OFFSET_DAYS
                : configuredOffsetDays;
        List<Integer> sorted = source.stream()
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
        if (sorted.isEmpty() || sorted.stream().anyMatch(d -> d < 1)) {
            throw new IllegalArgumentException("Dunning retry offset days must be strictly positive integers.");
        }
        return sorted;
    }

    public record ScheduledRetrySpec(int retryDayOffset, Instant scheduledAt) {
    }
}
