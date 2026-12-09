package com.meterflow.subscription.domain;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Canonical UTC calendar anchor preserving target day-of-month (1..31) across variable month lengths and leap years.
 */
public record BillingCycleAnchor(
        int anchorDay,
        Instant anchorTimestamp
) {
    public BillingCycleAnchor {
        Objects.requireNonNull(anchorTimestamp, "anchorTimestamp is required");
        anchorTimestamp = ZonedDateTime.ofInstant(anchorTimestamp, ZoneOffset.UTC).toInstant();
        if (anchorDay < 1 || anchorDay > 31) {
            throw new IllegalArgumentException("anchorDay must be between 1 and 31");
        }
    }

    public static BillingCycleAnchor fromInstant(Instant anchorTimestamp) {
        ZonedDateTime utc = ZonedDateTime.ofInstant(anchorTimestamp, ZoneOffset.UTC);
        return new BillingCycleAnchor(utc.getDayOfMonth(), utc.toInstant());
    }
}
