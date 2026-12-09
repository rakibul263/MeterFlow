package com.meterflow.webhook.api;

import java.time.Instant;
import java.util.UUID;

public record WebhookDeliveryAttemptResponse(
        UUID id,
        UUID webhookDeliveryId,
        int attemptNumber,
        WebhookAttemptTriggerType triggerType,
        int secretVersionUsed,
        long signedTimestamp,
        String signatureHeader,
        Integer httpStatus,
        Integer durationMs,
        String responseExcerpt,
        WebhookFailureCategory failureCategory,
        WebhookRetryDecision retryDecision,
        Instant nextRetryAt,
        Instant requestedAt,
        Instant respondedAt
) {
}
