package com.meterflow.metering.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Status and outcome projection of an {@code aggregation_runs} execution.
 */
public record AggregationRunResponse(
        UUID id,
        UUID organizationId,
        AggregationRunType runType,
        AggregationRunStatus status,
        UUID targetCustomerId,
        UUID targetMetricId,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        long eventsProcessed,
        long eventsSkipped,
        long eventsCorrected,
        long mismatchCount,
        List<ReconciliationMismatchDto> mismatches,
        String failureReason,
        Instant startedAt,
        Instant completedAt,
        UsageAggregationResponse result
) {
}
