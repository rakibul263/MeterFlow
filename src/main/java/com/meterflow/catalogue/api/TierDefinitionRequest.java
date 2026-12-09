package com.meterflow.catalogue.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Request defining one tier band in a graduated or volume tier charge component.
 */
public record TierDefinitionRequest(
        @Min(value = 1, message = "tierIndex must be >= 1")
        int tierIndex,

        @NotNull(message = "lowerBound is required")
        @DecimalMin(value = "0", message = "lowerBound must be >= 0")
        BigDecimal lowerBound,

        BigDecimal upperBound,

        @NotNull(message = "unitPrice is required")
        @DecimalMin(value = "0", message = "unitPrice must be >= 0")
        BigDecimal unitPrice,

        @DecimalMin(value = "0", message = "flatFee must be >= 0")
        BigDecimal flatFee
) {
}
