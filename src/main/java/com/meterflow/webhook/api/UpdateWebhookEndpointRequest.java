package com.meterflow.webhook.api;

import jakarta.validation.constraints.Size;

import java.util.Set;

public record UpdateWebhookEndpointRequest(
        @Size(max = 500, message = "Webhook endpoint url must not exceed 500 characters")
        String url,
        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description,
        Set<WebhookEventType> subscribedEvents,
        Boolean active
) {
}
