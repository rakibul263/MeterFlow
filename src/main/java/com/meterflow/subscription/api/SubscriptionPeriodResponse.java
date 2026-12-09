package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Public API snapshot representing a UTC half-open subscription billing period.
 */
public record SubscriptionPeriodResponse(
        UUID id,
        UUID organizationId,
        UUID subscriptionId,
        UUID pricingPlanVersionId,
        int periodIndex,
        Instant periodStart,
        Instant periodEnd,
        Instant graceEndsAt,
        boolean trial,
        SubscriptionPeriodStatus status,
        Instant closedAt
) {
}
