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
 * Request to register an organization-scoped effective-dated tax or VAT rule.
 */
public record CreateTaxRuleRequest(
        @NotBlank(message = "code is required")
        @Size(max = 64, message = "code must not exceed 64 characters")
        String code,

        @NotBlank(message = "name is required")
        @Size(max = 150, message = "name must not exceed 150 characters")
        String name,

        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @NotNull(message = "taxType is required")
        TaxType taxType,

        @NotNull(message = "ratePercent is required")
        @DecimalMin(value = "0.0", message = "ratePercent must be >= 0")
        @DecimalMax(value = "100.0", message = "ratePercent must be <= 100")
        BigDecimal ratePercent,

        TaxCalculationMode calculationMode,

        TaxCategoryScope appliesToCategory,

        @Min(value = 1, message = "priorityOrder must be >= 1")
        Integer priorityOrder,

        @NotNull(message = "effectiveFrom is required")
        Instant effectiveFrom,

        Instant effectiveTo,

        Boolean active
) {
    public TaxCalculationMode resolvedMode() {
        return calculationMode != null ? calculationMode : TaxCalculationMode.EXCLUSIVE;
    }

    public TaxCategoryScope resolvedCategory() {
        return appliesToCategory != null ? appliesToCategory : TaxCategoryScope.ALL;
    }

    public int resolvedPriority() {
        return priorityOrder != null ? priorityOrder : 1;
    }

    public boolean resolvedActive() {
        return active == null || Boolean.TRUE.equals(active);
    }
}
