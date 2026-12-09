package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request to create an organization-owned logical pricing plan.
 */
public record CreatePricingPlanRequest(
        @NotBlank(message = "code is required")
        @Size(max = 80, message = "code must not exceed 80 characters")
        String code,

        @NotBlank(message = "name is required")
        @Size(max = 150, message = "name must not exceed 150 characters")
        String name,

        @Size(max = 2000, message = "description must not exceed 2000 characters")
        String description,

        @NotNull(message = "currency is required")
        CurrencyCode currency
) {
}
