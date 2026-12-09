package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable audit trail record returned from subscription history APIs.
 */
public record SubscriptionHistoryResponse(
        UUID id,
        UUID organizationId,
        UUID subscriptionId,
        SubscriptionHistoryEventType eventType,
        SubscriptionStatus fromStatus,
        SubscriptionStatus toStatus,
        UUID fromPlanVersionId,
        UUID toPlanVersionId,
        Instant effectiveAt,
        UUID actorUserId,
        String actorIdentity,
        String reason,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
