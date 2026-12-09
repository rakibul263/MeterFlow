package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Audit revision entry capturing historical value transitions of an aggregation result.
 */
public record AggregationRevisionDto(
        UUID id,
        long revisionNumber,
        AggregationRevisionReason reason,
        BigDecimal previousValue,
        BigDecimal newValue,
        Long previousEventCount,
        long newEventCount,
        UUID triggerEventId,
        UUID runId,
        Instant createdAt
) {
}
