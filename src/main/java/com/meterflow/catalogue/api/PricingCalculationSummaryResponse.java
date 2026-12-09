package com.meterflow.catalogue.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Summary item returned by paginated pricing calculation history endpoints.
 */
public record PricingCalculationSummaryResponse(
        UUID calculationId,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        String planCode,
        int versionNumber,
        CurrencyCode currency,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        BigDecimal subtotalBeforeCommitment,
        BigDecimal minimumCommitmentAmount,
        BigDecimal commitmentTopUpAmount,
        BigDecimal finalTotalAmount,
        String roundingMode,
        Instant calculatedAt
) {
}
