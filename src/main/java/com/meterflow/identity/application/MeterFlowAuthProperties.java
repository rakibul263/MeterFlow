package com.meterflow.identity.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed password hashing and authentication rate-limit settings.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.security.auth")
public record MeterFlowAuthProperties(
        @Min(value = 10, message = "BCrypt work factor must be >= 10")
        @Max(value = 14, message = "BCrypt work factor must be <= 14")
        int bcryptStrength,
        boolean rateLimitEnabled,
        @Positive(message = "rateLimitMaxAttempts must be positive")
        int rateLimitMaxAttempts,
        @NotNull(message = "rateLimitWindow must not be null")
        Duration rateLimitWindow
) {
}
