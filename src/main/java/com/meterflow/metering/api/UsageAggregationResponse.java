package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Summary projection of an aggregated usage result over a customer, metric, and time window.
 */
public record UsageAggregationResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID metricId,
        String metricCode,
        AggregationType aggregationType,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        BigDecimal aggregatedValue,
        String latestValueText,
        PropertyDataType latestValueType,
        long eventCount,
        long resultRevision,
        long sourceVersion,
        Instant firstEventTimestamp,
        Instant lastEventTimestamp,
        Instant latestEventTimestamp,
        UUID latestEventId,
        Instant calculatedAt
) {
}
