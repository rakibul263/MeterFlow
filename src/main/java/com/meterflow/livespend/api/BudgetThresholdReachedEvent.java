package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published atomically when a customer budget crosses an active percentage threshold.
 */
public record BudgetThresholdReachedEvent(
        UUID alertId,
        UUID organizationId,
        UUID customerId,
        UUID budgetId,
        String budgetName,
        BudgetScope scope,
        UUID subscriptionId,
        UUID metricId,
        String billingPeriodKey,
        Instant periodStart,
        Instant periodEnd,
        int thresholdPercent,
        BigDecimal consumedAmount,
        BigDecimal budgetAmount,
        BigDecimal consumptionPercentage,
        CurrencyCode currency,
        Instant triggeredAt,
        UUID outboxEventId
) {
}
