package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Complete trace breakdown for a single priced component line.
 */
public record PricingCalculationLineResponse(
        UUID id,
        UUID pricingComponentId,
        int sortOrder,
        String componentName,
        String chargeType,
        UUID metricId,
        String metricCode,
        UUID aggregationId,
        Long aggregationRevision,
        BigDecimal originalQuantity,
        BigDecimal freeAllowanceQuantity,
        BigDecimal consumedAllowanceQuantity,
        BigDecimal billableQuantity,
        BigDecimal unitPrice,
        BigDecimal packageSize,
        PackageRoundingPolicy packageRoundingPolicy,
        BigDecimal packagesCharged,
        List<TierAllocationTrace> tierAllocations,
        BigDecimal minimumCommitmentAmount,
        BigDecimal commitmentTopUpAmount,
        BigDecimal preRoundingAmount,
        BigDecimal finalAmount,
        CurrencyCode currency,
        String roundingMode,
        Map<String, Object> tracePayload
) {
}
