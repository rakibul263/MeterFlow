package com.meterflow.catalogue.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Request configuring a single pricing component within a draft pricing plan version.
 */
public record PricingComponentRequest(
        @Min(value = 0, message = "sortOrder must be >= 0")
        int sortOrder,

        @NotBlank(message = "displayName is required")
        @Size(max = 150, message = "displayName must not exceed 150 characters")
        String displayName,

        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @NotBlank(message = "chargeType is required")
        @Size(max = 60, message = "chargeType must not exceed 60 characters")
        String chargeType,

        UUID metricId,

        @Size(max = 100, message = "metricCode must not exceed 100 characters")
        String metricCode,

        Boolean proratable,
        Boolean taxable,

        @NotNull(message = "configuration is required")
        @Valid
        ChargeConfigurationRequest configuration,

        @Valid
        List<TierDefinitionRequest> tiers,

        @Valid
        FreeAllowanceRequest freeAllowance,

        @Valid
        MinimumCommitmentRequest minimumCommitment
) {
    public boolean isProratable() {
        return Boolean.TRUE.equals(proratable);
    }

    public boolean isTaxable() {
        return taxable == null || Boolean.TRUE.equals(taxable);
    }
}
