package com.meterflow.subscription.application;

import com.meterflow.metering.api.BillingPeriodBoundaryProvider;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionPeriodJpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Subscription-backed implementation of Phase 3's {@link BillingPeriodBoundaryProvider} integration boundary,
 * resolving closed subscription period end timestamps for 72-hour late-event classification.
 */
@Service
public class SubscriptionPeriodBoundaryProvider implements BillingPeriodBoundaryProvider {

    private final SubscriptionPeriodJpaRepository periodRepository;

    public SubscriptionPeriodBoundaryProvider(SubscriptionPeriodJpaRepository periodRepository) {
        this.periodRepository = periodRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Instant> findClosedPeriodBoundary(UUID organizationId, UUID customerId, Instant eventTimestamp) {
        if (organizationId == null || customerId == null || eventTimestamp == null) {
            return Optional.empty();
        }
        List<Instant> closed = periodRepository.findClosedBoundariesForTimestamp(
                organizationId, customerId, eventTimestamp);
        return closed.isEmpty() ? Optional.empty() : Optional.of(closed.get(0));
    }
}
