package com.meterflow.shared.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Typed security baseline properties enforcing fail-fast startup when mandatory production origins are missing.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.security")
public record MeterFlowSecurityProperties(
        @NotBlank(message = "meterflow.security.api-realm must not be blank")
        String apiRealm,
        boolean swaggerEnabled,
        @NotEmpty(message = "meterflow.security.allowed-cors-origins must contain at least one explicit origin")
        List<@NotBlank(message = "CORS origin entry must not be blank") String> allowedCorsOrigins
) {
}
