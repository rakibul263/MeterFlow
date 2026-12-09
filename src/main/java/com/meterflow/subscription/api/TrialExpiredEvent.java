package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted when a trial subscription expires without paid conversion.
 */
public record TrialExpiredEvent(
        UUID subscriptionId,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanVersionId,
        Instant expiredAt
) {
}
