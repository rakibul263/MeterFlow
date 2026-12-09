package com.meterflow.identity.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed JWT signing and validation configuration.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.security.jwt")
public record MeterFlowJwtProperties(
        @NotBlank(message = "meterflow.security.jwt.secret must not be blank")
        @Size(min = 32, message = "meterflow.security.jwt.secret must be at least 32 characters for HS256")
        String secret,
        @NotBlank(message = "meterflow.security.jwt.issuer must not be blank")
        String issuer,
        @NotBlank(message = "meterflow.security.jwt.audience must not be blank")
        String audience,
        @NotNull(message = "meterflow.security.jwt.access-token-ttl must not be null")
        Duration accessTokenTtl,
        @NotNull(message = "meterflow.security.jwt.refresh-token-ttl must not be null")
        Duration refreshTokenTtl
) {
}
