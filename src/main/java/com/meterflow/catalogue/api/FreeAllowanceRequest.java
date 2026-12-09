package com.meterflow.catalogue.api;

import com.meterflow.metering.api.WindowGranularity;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Request configuring included free usage allowance explicitly bound to a window granularity.
 */
public record FreeAllowanceRequest(
        @NotNull(message = "allowanceQuantity is required")
        @DecimalMin(value = "0", message = "allowanceQuantity must be >= 0")
        BigDecimal allowanceQuantity,

        @NotNull(message = "windowGranularity is required")
        WindowGranularity windowGranularity,

        Boolean rolloverAllowed
) {
    public boolean isRolloverAllowed() {
        return Boolean.TRUE.equals(rolloverAllowed);
    }
}
