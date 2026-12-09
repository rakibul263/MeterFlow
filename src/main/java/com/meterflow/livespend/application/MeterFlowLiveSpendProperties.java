package com.meterflow.livespend.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed, validated configuration governing Phase 9 live spend estimation, Redis caching,
 * background refresh, and rate-limited manual refreshes.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.livespend")
public record MeterFlowLiveSpendProperties(
        boolean cacheEnabled,

        @NotNull(message = "meterflow.livespend.cache-ttl is required")
        Duration cacheTtl,

        @NotNull(message = "meterflow.livespend.max-stale-age is required")
        Duration maxStaleAge,

        boolean refreshSchedulerEnabled,

        @Min(value = 500, message = "meterflow.livespend.refresh-fixed-delay-ms must be >= 500")
        long refreshFixedDelayMs,

        @Min(value = 1, message = "meterflow.livespend.refresh-batch-size must be >= 1")
        @Max(value = 500, message = "meterflow.livespend.refresh-batch-size must be <= 500")
        int refreshBatchSize,

        boolean inlineEventRefreshEnabled,

        boolean manualRefreshRateLimitEnabled,

        @Min(value = 1, message = "meterflow.livespend.manual-refresh-max-requests must be >= 1")
        int manualRefreshMaxRequests,

        @NotNull(message = "meterflow.livespend.manual-refresh-window is required")
        Duration manualRefreshWindow,

        @NotNull(message = "meterflow.livespend.idempotency-ttl is required")
        Duration idempotencyTtl
) {
}
