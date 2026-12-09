package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Representation of an immediate or scheduled subscription plan/seat change.
 */
public record SubscriptionChangeResponse(
        UUID id,
        UUID organizationId,
        UUID subscriptionId,
        SubscriptionChangeType changeType,
        ChangeTiming timing,
        SubscriptionChangeStatus status,
        UUID fromPlanId,
        UUID fromPlanVersionId,
        UUID toPlanId,
        UUID toPlanVersionId,
        int fromSeatCount,
        int toSeatCount,
        Instant effectiveAt,
        Instant appliedAt,
        String reason,
        String requestedBy,
        ProrationAdjustmentResponse prorationAdjustment,
        Instant createdAt
) {
}
