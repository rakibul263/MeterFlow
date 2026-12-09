package com.meterflow.livespend.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Request updating an existing budget configuration without mutating historical alert snapshots.
 */
public record UpdateBudgetRequest(
        @Size(max = 150, message = "name must not exceed 150 characters")
        String name,

        @DecimalMin(value = "0.01", message = "budgetAmount must be greater than 0")
        BigDecimal budgetAmount,

        List<Integer> thresholds,

        Boolean active
) {
}
