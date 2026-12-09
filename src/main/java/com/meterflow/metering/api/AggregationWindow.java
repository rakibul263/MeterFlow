package com.meterflow.metering.api;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Half-open UTC aggregation interval {@code [windowStart, windowEnd)}.
 */
public record AggregationWindow(
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd
) {

    public AggregationWindow {
        if (granularity == null) {
            throw new IllegalArgumentException("Window granularity is required");
        }
        if (windowStart == null || windowEnd == null) {
            throw new IllegalArgumentException("Window start and end must not be null");
        }
        if (!windowEnd.isAfter(windowStart)) {
            throw new IllegalArgumentException("windowEnd must be strictly after windowStart");
        }
    }

    public boolean contains(Instant eventTimestamp) {
        return eventTimestamp != null
                && !eventTimestamp.isBefore(windowStart)
                && eventTimestamp.isBefore(windowEnd);
    }

    public static AggregationWindow hourly(Instant timestamp) {
        Instant start = timestamp.truncatedTo(ChronoUnit.HOURS);
        return new AggregationWindow(WindowGranularity.HOURLY, start, start.plus(1, ChronoUnit.HOURS));
    }

    public static AggregationWindow daily(Instant timestamp) {
        Instant start = timestamp.truncatedTo(ChronoUnit.DAYS);
        return new AggregationWindow(WindowGranularity.DAILY, start, start.plus(1, ChronoUnit.DAYS));
    }

    public static AggregationWindow monthly(Instant timestamp) {
        ZonedDateTime zdt = ZonedDateTime.ofInstant(timestamp, ZoneOffset.UTC);
        ZonedDateTime monthStart = zdt.withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS);
        ZonedDateTime monthEnd = monthStart.plusMonths(1);
        return new AggregationWindow(WindowGranularity.MONTHLY, monthStart.toInstant(), monthEnd.toInstant());
    }

    public static AggregationWindow custom(Instant startInclusive, Instant endExclusive) {
        return new AggregationWindow(WindowGranularity.CUSTOM, startInclusive, endExclusive);
    }

    public static AggregationWindow alignedFor(WindowGranularity granularity, Instant timestamp) {
        return switch (granularity) {
            case HOURLY -> hourly(timestamp);
            case DAILY -> daily(timestamp);
            case MONTHLY -> monthly(timestamp);
            case CUSTOM -> throw new IllegalArgumentException("CUSTOM window requires explicit start and end");
        };
    }
}
