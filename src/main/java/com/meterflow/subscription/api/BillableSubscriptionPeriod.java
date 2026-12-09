package com.meterflow.subscription.api;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.UUID;

/**
 * Authoritative read projection of an eligible subscription billing period exported by
 * {@code subscription::api} for downstream batch billing and invoicing.
 */
public record BillableSubscriptionPeriod(
        UUID subscriptionPeriodId,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        CurrencyCode currency,
        BillingCycle billingCycle,
        SubscriptionStatus subscriptionStatus,
        SubscriptionPeriodStatus periodStatus,
        int seatCount,
        boolean usageEligible,
        int periodIndex,
        Instant periodStart,
        Instant periodEnd,
        Instant graceEndsAt,
        Instant cancelledAt,
        Instant pausedAt,
        Instant closedAt
) {

    /**
     * Effective billing period upper bound truncated strictly to immediate cancellation boundary
     * when a subscription cancelled prior to nominal period end.
     */
    public Instant effectivePeriodEnd() {
        if (subscriptionStatus == SubscriptionStatus.CANCELLED
                && cancelledAt != null
                && cancelledAt.isBefore(periodEnd)
                && cancelledAt.isAfter(periodStart)) {
            return cancelledAt;
        }
        return periodEnd;
    }
}
