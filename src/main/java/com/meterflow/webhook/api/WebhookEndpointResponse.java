package com.meterflow.webhook.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Safe endpoint summary DTO omitting raw signing secrets.
 */
public record WebhookEndpointResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        String url,
        String description,
        boolean active,
        Set<WebhookEventType> subscribedEvents,
        String activeSecretPrefix,
        int activeSecretVersion,
        Instant lastSucceededAt,
        Instant lastFailedAt,
        Instant deactivatedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
