package com.meterflow.shared.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed Redis cache infrastructure settings.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.redis")
public record MeterFlowRedisProperties(
        boolean enabled,
        @NotNull(message = "meterflow.redis.default-ttl must not be null")
        Duration defaultTtl,
        @NotBlank(message = "meterflow.redis.key-prefix must not be blank")
        String keyPrefix
) {
}
