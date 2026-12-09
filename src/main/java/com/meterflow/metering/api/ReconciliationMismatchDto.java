package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Discrepancy detected between incremental aggregation and independent raw-event recomputation.
 */
public record ReconciliationMismatchDto(
        UUID aggregationId,
        UUID customerId,
        UUID metricId,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        BigDecimal existingValue,
        BigDecimal recomputedValue,
        long existingEventCount,
        long recomputedEventCount,
        boolean corrected
) {
}
