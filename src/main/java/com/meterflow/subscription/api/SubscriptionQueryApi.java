package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public query facade exported by {@code subscription::api} for downstream invoicing and simulation modules.
 */
public interface SubscriptionQueryApi {

    Optional<SubscriptionResponse> findSubscription(UUID organizationId, UUID subscriptionId);

    Optional<SubscriptionPeriodResponse> findOpenPeriod(UUID organizationId, UUID subscriptionId);

    Optional<SubscriptionPeriodResponse> findPeriod(UUID organizationId, UUID periodId);

    List<ProrationAdjustmentResponse> findProrationAdjustments(UUID organizationId, UUID subscriptionId);

    List<BillableSubscriptionPeriod> findBillablePeriods(
            UUID organizationId,
            Instant periodEndCutoff,
            UUID customerId,
            UUID subscriptionId
    );

    List<ProrationAdjustmentResponse> findProrationAdjustmentsInWindow(
            UUID organizationId,
            UUID subscriptionId,
            Instant windowStart,
            Instant windowEnd
    );

    List<SubscriptionResponse> findCustomerSubscriptions(UUID organizationId, UUID customerId);

    List<SubscriptionResponse> findSubscriptionsByStatuses(
            java.util.Collection<SubscriptionStatus> statuses,
            int page,
            int size
    );
}
