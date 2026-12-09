package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record BudgetAlertResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID budgetId,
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
        AlertDeliveryStatus deliveryStatus,
        UUID outboxEventId,
        Instant triggeredAt
) {
}
