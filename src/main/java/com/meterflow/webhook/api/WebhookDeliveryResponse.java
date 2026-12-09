package com.meterflow.webhook.api;

import java.time.Instant;
import java.util.UUID;

public record WebhookDeliveryResponse(
        UUID id,
        UUID organizationId,
        UUID webhookEventId,
        UUID webhookEndpointId,
        WebhookEventType eventType,
        WebhookDeliveryStatus status,
        int attemptCount,
        Instant nextRetryAt,
        Instant lastAttemptAt,
        Integer lastHttpStatus,
        WebhookFailureCategory lastFailureCategory,
        String lastFailureReason,
        Instant succeededAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
