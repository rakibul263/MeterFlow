package com.meterflow.catalogue.api;

import com.meterflow.metering.api.WindowGranularity;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Immutable UTC half-open calculation window [windowStart, windowEnd).
 */
public record PricingPeriod(
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd
) {
    public PricingPeriod {
        Objects.requireNonNull(granularity, "granularity is required");
        Objects.requireNonNull(windowStart, "windowStart is required");
        Objects.requireNonNull(windowEnd, "windowEnd is required");
        if (!windowEnd.isAfter(windowStart)) {
            throw new IllegalArgumentException("windowEnd must be strictly after windowStart");
        }
        windowStart = ZonedDateTime.ofInstant(windowStart, ZoneOffset.UTC).toInstant();
        windowEnd = ZonedDateTime.ofInstant(windowEnd, ZoneOffset.UTC).toInstant();
    }
}
