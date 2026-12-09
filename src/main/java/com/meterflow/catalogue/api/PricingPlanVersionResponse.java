package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Full versioned pricing configuration returned to API callers and downstream modules.
 */
public record PricingPlanVersionResponse(
        UUID id,
        UUID pricingPlanId,
        UUID organizationId,
        String planCode,
        String planName,
        int versionNumber,
        PricingPlanVersionStatus status,
        BillingCycle billingCycle,
        CurrencyCode currency,
        Instant effectiveFrom,
        Instant publishedAt,
        Instant archivedAt,
        MinimumCommitmentSpec planMinimumCommitment,
        List<PricingComponentResponse> components
) {
}
