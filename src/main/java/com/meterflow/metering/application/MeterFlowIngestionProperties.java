package com.meterflow.metering.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed configuration governing batch ingestion limits, property safety bounds,
 * late-arrival grace windows, and transactional outbox chunking.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.ingestion")
public record MeterFlowIngestionProperties(
        @Min(1) @Max(1000)
        int maxBatchSize,
        @Positive
        long maxPayloadBytes,
        @Min(1) @Max(100)
        int maxPropertiesPerEvent,
        @Min(8) @Max(128)
        int maxPropertyKeyLength,
        @Min(32) @Max(4096)
        int maxPropertyValueLength,
        @NotNull
        Duration maxFutureSkew,
        @NotNull
        Duration lateGraceWindow,
        @NotNull
        Duration maxEventAge,
        @Min(1) @Max(1000)
        int outboxChunkSize,
        boolean outboxRelayEnabled,
        @Positive
        long outboxRelayFixedDelayMs,
        @Min(1) @Max(500)
        int outboxRelayBatchSize,
        @Min(1) @Max(10)
        int outboxMaxRetries
) {
}

