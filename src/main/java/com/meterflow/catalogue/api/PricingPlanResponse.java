package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.UUID;

/**
 * Response representation of an organization-owned logical pricing plan.
 */
public record PricingPlanResponse(
        UUID id,
        UUID organizationId,
        String code,
        String name,
        String description,
        CurrencyCode currency,
        PricingPlanStatus status,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
