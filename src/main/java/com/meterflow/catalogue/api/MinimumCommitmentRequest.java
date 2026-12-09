package com.meterflow.catalogue.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Request configuring a monetary minimum commitment (distinct from minimum quantity).
 */
public record MinimumCommitmentRequest(
        @NotNull(message = "minimumAmount is required")
        @DecimalMin(value = "0", message = "minimumAmount must be >= 0")
        BigDecimal minimumAmount,

        CurrencyCode currency
) {
}
