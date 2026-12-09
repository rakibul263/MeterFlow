package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Focused usage and estimated charge breakdown per billable metric for the active period.
 */
public record SpendBreakdownResponse(
        boolean estimate,
        String estimateDisclaimer,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        CurrencyCode currency,
        BigDecimal estimatedRecurringCharges,
        BigDecimal estimatedUsageCharges,
        BigDecimal estimatedPackageCharges,
        BigDecimal estimatedMinimumCommitmentImpact,
        BigDecimal estimatedProrationAmount,
        BigDecimal estimatedPreTaxAmount,
        List<MetricSpendBreakdownItem> metrics,
        Instant lastUpdatedAt,
        boolean fresh,
        boolean cacheHit
) {
}
