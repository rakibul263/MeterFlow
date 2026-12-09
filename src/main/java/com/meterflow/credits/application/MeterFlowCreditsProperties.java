package com.meterflow.credits.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Validated configuration properties for Phase 8 credit expiration, numbering,
 * late-event adjustment detection, and idempotency TTL.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.credits")
public record MeterFlowCreditsProperties(
        boolean expirationSchedulerEnabled,
        @Min(500) @Max(3600000) long expirationFixedDelayMs,
        @Min(1) @Max(1000) int expirationBatchSize,
        boolean lateAdjustmentAutoDetectEnabled,
        @NotBlank String creditNoteNumberPrefix,
        @NotNull Duration idempotencyTtl
) {
}
