package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted when a subscription period closes (entering the 72h grace window).
 */
public record SubscriptionPeriodClosedEvent(
        UUID subscriptionId,
        UUID periodId,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanVersionId,
        Instant periodStart,
        Instant periodEnd,
        Instant graceEndsAt
) {
}
