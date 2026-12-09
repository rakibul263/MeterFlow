package com.meterflow.webhook.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReplayWebhookDeliveryRequest(
        @NotBlank(message = "Audit reason is required for manual webhook replay")
        @Size(max = 500, message = "Reason must not exceed 500 characters")
        String reason
) {
}
