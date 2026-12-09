package com.meterflow.subscription.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed configuration governing subscription scheduling batch sizes, downgrade policy,
 * and command idempotency retention.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.subscription")
public record MeterFlowSubscriptionProperties(
        boolean schedulerEnabled,
        @Positive
        long schedulerFixedDelayMs,
        @Min(1) @Max(500)
        int schedulerBatchSize,
        boolean allowImmediateDowngrades,
        @NotNull
        Duration idempotencyTtl
) {
}
