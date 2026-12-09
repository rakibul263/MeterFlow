package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted when a trial subscription converts cleanly to ACTIVE.
 */
public record TrialConvertedEvent(
        UUID subscriptionId,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanVersionId,
        Instant convertedAt,
        Instant firstPeriodStart,
        Instant firstPeriodEnd
) {
}
