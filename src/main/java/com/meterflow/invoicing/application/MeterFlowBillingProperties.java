package com.meterflow.invoicing.application;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed configuration governing Spring Batch billing partitions, chunking, worker pools,
 * invoice numbering prefix, payment terms, and idempotency retention.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.billing")
public record MeterFlowBillingProperties(
        @NotNull @Valid BatchProperties batch,
        @Min(0) @Max(365) int defaultDueDays,
        @NotBlank String invoiceNumberPrefix,
        @NotNull Duration idempotencyTtl
) {
    public record BatchProperties(
            @Min(1) @Max(500) int chunkSize,
            @Min(1) @Max(32) int partitions,
            @Min(1) @Max(16) int workerThreads,
            @Min(0) int skipLimit
    ) {
    }
}
