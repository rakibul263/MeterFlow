package com.meterflow.catalogue.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Single-call complete explainable breakdown of a pricing calculation.
 */
public record PricingCalculationTraceResponse(
        UUID calculationId,
        UUID organizationId,
        UUID customerId,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        String planCode,
        String planName,
        int versionNumber,
        CurrencyCode currency,
        WindowGranularity granularity,
        Instant windowStart,
        Instant windowEnd,
        BigDecimal subtotalBeforeCommitment,
        BigDecimal minimumCommitmentAmount,
        BigDecimal commitmentTopUpAmount,
        BigDecimal preRoundingTotal,
        BigDecimal finalTotalAmount,
        String roundingMode,
        Instant calculatedAt,
        Map<String, Object> traceSummary,
        List<PricingCalculationLineResponse> lines
) {
}
