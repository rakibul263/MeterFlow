package com.meterflow.metering.application;

import com.meterflow.metering.api.WindowGranularity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Typed configuration governing incremental aggregation windows, chunk sizes,
 * scheduled catch-up polling, and optional derived Redis caching.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.aggregation")
public record MeterFlowAggregationProperties(
        @NotEmpty
        List<WindowGranularity> enabledGranularities,
        @Min(50) @Max(5000)
        int recomputeChunkSize,
        @Min(10) @Max(2000)
        int catchupBatchSize,
        boolean catchupSchedulerEnabled,
        @Positive
        long catchupFixedDelayMs,
        boolean cacheEnabled,
        @NotNull
        Duration cacheTtl
) {
}
