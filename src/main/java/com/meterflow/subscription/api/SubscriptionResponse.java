package com.meterflow.subscription.api;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.UUID;

/**
 * Public API snapshot representing a customer subscription.
 */
public record SubscriptionResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        CurrencyCode currency,
        BillingCycle billingCycle,
        SubscriptionStatus status,
        int seatCount,
        boolean usageEligible,
        int anchorDay,
        Instant startedAt,
        Instant currentPeriodStart,
        Instant currentPeriodEnd,
        Instant nextRenewalAt,
        Instant trialStart,
        Instant trialEnd,
        boolean trialAutoConvert,
        boolean trialUsageIncluded,
        boolean cancelAtPeriodEnd,
        Instant cancellationRequestedAt,
        Instant cancellationEffectiveAt,
        Instant cancelledAt,
        Instant pausedAt,
        Instant resumedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
