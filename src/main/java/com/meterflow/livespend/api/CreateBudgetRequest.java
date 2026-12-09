package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request creating a tenant-scoped customer, subscription, or metric spend budget.
 */
public record CreateBudgetRequest(
        @NotNull(message = "customerId is required")
        UUID customerId,

        UUID subscriptionId,

        UUID metricId,

        @NotBlank(message = "name is required")
        @Size(max = 150, message = "name must not exceed 150 characters")
        String name,

        @NotNull(message = "budgetAmount is required")
        @DecimalMin(value = "0.01", message = "budgetAmount must be greater than 0")
        BigDecimal budgetAmount,

        @NotNull(message = "currency is required")
        CurrencyCode currency,

        BudgetPeriodType periodType,

        List<Integer> thresholds
) {
}
