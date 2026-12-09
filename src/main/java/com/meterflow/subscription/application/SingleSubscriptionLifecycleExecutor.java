package com.meterflow.subscription.application;

import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Per-subscription isolated {@code REQUIRES_NEW} transaction executor paired with
 * {@code FOR UPDATE SKIP LOCKED} row claiming for multi-instance lifecycle batch safety.
 */
@Service
public class SingleSubscriptionLifecycleExecutor {

    private final SubscriptionJpaRepository subscriptionRepository;
    private final SubscriptionManagementService managementService;

    public SingleSubscriptionLifecycleExecutor(
            SubscriptionJpaRepository subscriptionRepository,
            SubscriptionManagementService managementService
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.managementService = managementService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public SubscriptionStatus processSingleTrial(UUID subscriptionId, Instant now) {
        SubscriptionEntity locked = subscriptionRepository.claimDueTrialById(subscriptionId, now).orElse(null);
        if (locked == null) {
            return null;
        }
        return managementService.processDueTrial(locked, now);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public SubscriptionManagementService.PeriodAdvanceOutcome processSingleActivePeriodEnd(UUID subscriptionId, Instant now) {
        SubscriptionEntity locked = subscriptionRepository.claimDueActiveById(subscriptionId, now).orElse(null);
        if (locked == null) {
            return null;
        }
        return managementService.processDueActivePeriodEnd(locked, now);
    }
}
