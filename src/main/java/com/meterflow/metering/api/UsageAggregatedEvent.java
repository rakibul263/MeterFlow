package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Internal domain event emitted when a usage aggregation window is created, incremented, or recomputed.
 */
public record UsageAggregatedEvent(
        UUID aggregationId,
        UUID organizationId,
        UUID customerId,
        UUID metricId,
        String metricCode,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        BigDecimal aggregatedValue,
        long eventCount,
        long resultRevision
) {
}
