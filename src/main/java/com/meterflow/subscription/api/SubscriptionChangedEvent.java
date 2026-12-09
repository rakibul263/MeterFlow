package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted when subscription state or pricing plan assignment transitions.
 */
public record SubscriptionChangedEvent(
        UUID subscriptionId,
        UUID organizationId,
        UUID changeId,
        SubscriptionHistoryEventType eventType,
        SubscriptionStatus fromStatus,
        SubscriptionStatus toStatus,
        UUID fromPlanVersionId,
        UUID toPlanVersionId,
        Instant effectiveAt
) {
}
