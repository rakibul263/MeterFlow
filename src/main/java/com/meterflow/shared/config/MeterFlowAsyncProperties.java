package com.meterflow.shared.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Bounded executor configuration for Spring {@code @Async} and Modulith event listeners.
 *
 * <p>An unbounded thread-per-event executor lets a burst of usage aggregations open more
 * database transactions than the Hikari pool can serve, which turns the event publication
 * registry into a retry backlog. Keeping the listener fan-out bounded provides natural
 * backpressure while leaving pool headroom for HTTP requests and schedulers.</p>
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.async")
public record MeterFlowAsyncProperties(
        @Min(value = 1, message = "meterflow.async.core-pool-size must be at least 1")
        int corePoolSize,
        @Min(value = 1, message = "meterflow.async.max-pool-size must be at least 1")
        int maxPoolSize,
        @Min(value = 0, message = "meterflow.async.queue-capacity must not be negative")
        int queueCapacity,
        @NotBlank(message = "meterflow.async.thread-name-prefix must not be blank")
        String threadNamePrefix,
        @Min(value = 0, message = "meterflow.async.await-termination-seconds must not be negative")
        int awaitTerminationSeconds
) {

    @AssertTrue(message = "meterflow.async.core-pool-size must not exceed max-pool-size")
    public boolean isPoolSizeValid() {
        return corePoolSize <= maxPoolSize;
    }
}
