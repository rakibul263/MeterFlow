package com.meterflow.metering.application;

import com.meterflow.metering.api.BillingPeriodBoundaryProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Fallback Phase 3 boundary provider returning empty when no Subscription module bean is active.
 */
@Component
@ConditionalOnMissingBean(BillingPeriodBoundaryProvider.class)
public class NoOpBillingPeriodBoundaryProvider implements BillingPeriodBoundaryProvider {

    @Override
    public Optional<Instant> findClosedPeriodBoundary(UUID organizationId, UUID customerId, Instant eventTimestamp) {
        return Optional.empty();
    }
}

