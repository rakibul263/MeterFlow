package com.meterflow.livespend.api;

import com.meterflow.invoicing.api.EstimatedTaxLineResponse;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.SubscriptionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Customer-facing live-spend estimate representation.
 * Explicitly marked as a non-final estimate derived from aggregated usage and immutable plan pricing.
 */
public record LiveSpendEstimateResponse(
        boolean estimate,
        String estimateDisclaimer,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        SubscriptionStatus subscriptionStatus,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        CurrencyCode currency,
        UUID pricingPlanId,
        UUID pricingPlanVersionId,
        String planCode,
        String planName,
        int versionNumber,
        BigDecimal estimatedRecurringCharges,
        BigDecimal estimatedUsageCharges,
        BigDecimal estimatedPackageCharges,
        BigDecimal estimatedMinimumCommitmentImpact,
        BigDecimal estimatedProrationAmount,
        BigDecimal estimatedPreTaxAmount,
        boolean taxDetermined,
        BigDecimal estimatedTaxAmount,
        String taxDeterminationNote,
        List<EstimatedTaxLineResponse> estimatedTaxLines,
        BigDecimal estimatedTotalBeforeCredits,
        BigDecimal eligibleCreditBalance,
        BigDecimal estimatedCreditOffset,
        BigDecimal estimatedAmountDue,
        BigDecimal budgetLimit,
        BigDecimal budgetConsumed,
        BigDecimal remainingBudget,
        BigDecimal budgetConsumptionPercentage,
        List<BudgetConsumptionSummaryResponse> budgets,
        List<MetricSpendBreakdownItem> metricBreakdown,
        Instant lastUpdatedAt,
        boolean fresh,
        boolean cacheHit,
        EstimateFreshnessStatus freshnessStatus,
        String cacheSource
) {
}
