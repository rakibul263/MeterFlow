package com.meterflow.subscription.api;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Controlled module boundary exported by {@code subscription::api} allowing {@code payments}
 * to trigger validated dunning status transitions without accessing internal repositories.
 */
public interface SubscriptionDunningApi {

    Optional<SubscriptionResponse> markPastDue(
            UUID organizationId,
            UUID subscriptionId,
            UUID actorUserId,
            String actorIdentity,
            String reason
    );

    Optional<SubscriptionResponse> suspendSubscriptionForNonPayment(
            UUID organizationId,
            UUID subscriptionId,
            UUID actorUserId,
            String actorIdentity,
            String reason
    );

    List<SubscriptionResponse> suspendCustomerSubscriptionsForNonPayment(
            UUID organizationId,
            UUID customerId,
            UUID actorUserId,
            String actorIdentity,
            String reason
    );

    List<SubscriptionResponse> reactivateCustomerSubscriptionsFromDunning(
            UUID organizationId,
            UUID customerId,
            Set<UUID> stillBlockedSubscriptionIds,
            UUID actorUserId,
            String actorIdentity,
            String reason
    );
}
