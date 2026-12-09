package com.meterflow.shared.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed observability and diagnostics properties.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.observability")
public record MeterFlowObservabilityProperties(
        @NotBlank(message = "meterflow.observability.correlation-header must not be blank")
        String correlationHeader,
        boolean includeErrorDetails
) {
}
