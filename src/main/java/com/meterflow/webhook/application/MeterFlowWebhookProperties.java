package com.meterflow.webhook.application;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

@Validated
@ConfigurationProperties(prefix = "meterflow.webhook")
public record MeterFlowWebhookProperties(
        @NotBlank(message = "meterflow.webhook.secret-encryption-key must not be blank")
        @Size(min = 32, message = "meterflow.webhook.secret-encryption-key must be at least 32 characters")
        String secretEncryptionKey,
        @DefaultValue("2026-01") String apiVersion,
        @DefaultValue("P1D") Duration secretGracePeriod,
        @Valid SecurityConfig security,
        @Valid DeliveryConfig delivery
) {
    public record SecurityConfig(
            @DefaultValue("true") boolean requireHttps,
            @DefaultValue("false") boolean allowPrivateTargets,
            @DefaultValue("false") boolean allowRedirects,
            @NotNull @DefaultValue("PT3S") Duration connectTimeout,
            @NotNull @DefaultValue("PT5S") Duration readTimeout,
            @Min(256) @DefaultValue("4096") int maxResponseBytes,
            @NotNull @DefaultValue("PT5M") Duration signatureTolerance
    ) {
    }

    public record DeliveryConfig(
            @DefaultValue("true") boolean schedulerEnabled,
            @Min(100) @DefaultValue("2000") long schedulerFixedDelayMs,
            @Min(1) @DefaultValue("50") int schedulerBatchSize,
            @NotNull @DefaultValue("PT2M") Duration processingLease,
            @Min(1) @DefaultValue("7") int maxAttempts,
            @NotEmpty @DefaultValue({"60", "300", "900", "3600", "21600", "86400"}) List<Long> retryBackoffSeconds,
            @Min(1) @DefaultValue("1") long minRetryAfterSeconds,
            @Min(1) @DefaultValue("86400") long maxRetryAfterSeconds
    ) {
    }
}
