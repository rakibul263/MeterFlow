package com.meterflow.webhook.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record RotateWebhookSecretRequest(
        Boolean revokePreviousImmediately,
        @Min(value = 0, message = "Grace period hours must be non-negative")
        @Max(value = 168, message = "Grace period hours must not exceed 168 hours")
        Integer graceHours,
        @Size(max = 500, message = "Reason must not exceed 500 characters")
        String reason
) {
}
