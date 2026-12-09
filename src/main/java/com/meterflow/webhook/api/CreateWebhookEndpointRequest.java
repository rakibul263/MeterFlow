package com.meterflow.webhook.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

public record CreateWebhookEndpointRequest(
        @NotBlank(message = "Webhook endpoint url is required")
        @Size(max = 500, message = "Webhook endpoint url must not exceed 500 characters")
        String url,
        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description,
        UUID customerId,
        @NotEmpty(message = "At least one subscribed event type is required")
        Set<WebhookEventType> subscribedEvents,
        Boolean active
) {
}
