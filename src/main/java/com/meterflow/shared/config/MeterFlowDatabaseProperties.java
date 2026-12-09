package com.meterflow.shared.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed PostgreSQL runtime configuration validated at application startup.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.database")
public record MeterFlowDatabaseProperties(
        @NotBlank(message = "meterflow.database.timezone must not be blank")
        String timezone,
        @Positive(message = "meterflow.database.statement-timeout-ms must be positive")
        int statementTimeoutMs
) {
}
