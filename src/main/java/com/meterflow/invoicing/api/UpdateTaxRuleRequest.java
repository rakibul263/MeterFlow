package com.meterflow.invoicing.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Request to update a tax rule definition while preserving historical invoice snapshots.
 */
public record UpdateTaxRuleRequest(
        @NotBlank(message = "name is required")
        @Size(max = 150, message = "name must not exceed 150 characters")
        String name,

        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @NotNull(message = "ratePercent is required")
        @DecimalMin(value = "0.0", message = "ratePercent must be >= 0")
        @DecimalMax(value = "100.0", message = "ratePercent must be <= 100")
        BigDecimal ratePercent,

        TaxCalculationMode calculationMode,

        TaxCategoryScope appliesToCategory,

        @Min(value = 1, message = "priorityOrder must be >= 1")
        Integer priorityOrder,

        Instant effectiveTo,

        Boolean active
) {
}
