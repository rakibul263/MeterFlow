package com.meterflow.subscription.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published transactionally when a new subscription is created.
 */
public record SubscriptionCreatedEvent(
        UUID subscriptionId,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        SubscriptionStatus status,
        CurrencyCode currency,
        Instant startedAt
) {
}
