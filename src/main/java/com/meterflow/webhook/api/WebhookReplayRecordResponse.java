package com.meterflow.webhook.api;

import java.time.Instant;
import java.util.UUID;

public record WebhookReplayRecordResponse(
        UUID id,
        UUID webhookDeliveryId,
        UUID webhookEventId,
        UUID attemptId,
        UUID requestedByUserId,
        String requestedByIdentity,
        String reason,
        String idempotencyKey,
        Instant requestedAt
) {
}
