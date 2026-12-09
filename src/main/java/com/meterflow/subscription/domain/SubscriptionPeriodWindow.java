package com.meterflow.subscription.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Immutable UTC half-open subscription period interval [periodStart, periodEnd)
 * plus associated 72-hour late-event grace boundary.
 */
public record SubscriptionPeriodWindow(
        Instant periodStart,
        Instant periodEnd,
        Instant graceEndsAt
) {
    public static final Duration LATE_GRACE_WINDOW = Duration.ofHours(72);

    public SubscriptionPeriodWindow {
        Objects.requireNonNull(periodStart, "periodStart is required");
        Objects.requireNonNull(periodEnd, "periodEnd is required");
        periodStart = ZonedDateTime.ofInstant(periodStart, ZoneOffset.UTC).toInstant();
        periodEnd = ZonedDateTime.ofInstant(periodEnd, ZoneOffset.UTC).toInstant();
        if (!periodEnd.isAfter(periodStart)) {
            throw new IllegalArgumentException("periodEnd must be strictly after periodStart");
        }
        graceEndsAt = graceEndsAt != null
                ? ZonedDateTime.ofInstant(graceEndsAt, ZoneOffset.UTC).toInstant()
                : periodEnd.plus(LATE_GRACE_WINDOW);
    }

    public static SubscriptionPeriodWindow of(Instant periodStart, Instant periodEnd) {
        return new SubscriptionPeriodWindow(periodStart, periodEnd, periodEnd.plus(LATE_GRACE_WINDOW));
    }

    public boolean contains(Instant timestamp) {
        Objects.requireNonNull(timestamp, "timestamp is required");
        return !timestamp.isBefore(periodStart) && timestamp.isBefore(periodEnd);
    }
}
