package com.meterflow.metering.api;

import com.meterflow.shared.api.PagedResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Complete explainability and audit trace for a single aggregation result.
 */
public record UsageAggregationTraceResponse(
        UUID aggregationId,
        UUID organizationId,
        UUID customerId,
        UUID metricId,
        String metricCode,
        String metricName,
        String unit,
        AggregationType aggregationType,
        String eventProperty,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        List<MetricFilterDto> appliedFilters,
        BigDecimal aggregatedValue,
        String latestValueText,
        PropertyDataType latestValueType,
        long eventCount,
        long resultRevision,
        long sourceVersion,
        Instant calculatedAt,
        List<AggregationRevisionDto> revisionHistory,
        PagedResponse<TracedSourceEventResponse> sourceEvents
) {
}
