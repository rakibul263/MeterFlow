package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.UUID;

/**
 * Summary entry returned in paginated plan version listings.
 */
public record PricingPlanVersionSummaryResponse(
        UUID id,
        UUID pricingPlanId,
        UUID organizationId,
        int versionNumber,
        PricingPlanVersionStatus status,
        BillingCycle billingCycle,
        CurrencyCode currency,
        Instant effectiveFrom,
        Instant publishedAt,
        Instant archivedAt,
        Instant createdAt,
        Instant updatedAt
) {
}
