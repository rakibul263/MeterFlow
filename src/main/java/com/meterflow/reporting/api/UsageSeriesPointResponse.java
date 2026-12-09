package com.meterflow.reporting.api;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.WindowGranularity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record UsageSeriesPointResponse(
        UUID metricId,
        String metricCode,
        String metricName,
        String unit,
        AggregationType aggregationType,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        BigDecimal aggregatedValue,
        long eventCount,
        long resultRevision
) {
}
