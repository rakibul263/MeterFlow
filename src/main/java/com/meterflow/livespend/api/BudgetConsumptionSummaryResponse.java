package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Current-period consumption, remaining headroom, percentage, and threshold indicators for a budget.
 */
public record BudgetConsumptionSummaryResponse(
        UUID budgetId,
        String budgetName,
        BudgetScope scope,
        UUID subscriptionId,
        UUID metricId,
        BigDecimal budgetLimit,
        BigDecimal budgetConsumed,
        BigDecimal remainingBudget,
        BigDecimal consumptionPercentage,
        CurrencyCode currency,
        String billingPeriodKey,
        String consumptionBasis,
        List<BudgetThresholdProgressResponse> thresholdStates
) {
}
