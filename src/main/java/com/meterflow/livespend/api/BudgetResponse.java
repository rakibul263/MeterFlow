package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BudgetResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID metricId,
        BudgetScope scope,
        String name,
        BigDecimal budgetAmount,
        CurrencyCode currency,
        BudgetPeriodType periodType,
        List<Integer> thresholds,
        boolean active,
        BudgetStatus status,
        long version,
        Instant createdAt,
        Instant updatedAt,
        Instant deactivatedAt
) {
}
