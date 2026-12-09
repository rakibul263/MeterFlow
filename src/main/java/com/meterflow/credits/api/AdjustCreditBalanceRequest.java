package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record AdjustCreditBalanceRequest(
        @NotNull(message = "currency is required")
        CurrencyCode currency,
        @NotNull(message = "direction is required")
        CreditAdjustmentDirection direction,
        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be strictly positive")
        BigDecimal amount,
        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason,
        Boolean allowFrozenOverride,
        UUID referenceId
) {
    public boolean isAllowFrozenOverride() {
        return Boolean.TRUE.equals(allowFrozenOverride);
    }
}
