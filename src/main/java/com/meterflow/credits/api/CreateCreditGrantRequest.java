package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreateCreditGrantRequest(
        @NotNull(message = "currency is required")
        CurrencyCode currency,
        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be strictly positive")
        BigDecimal amount,
        @NotNull(message = "category is required")
        CreditGrantCategory category,
        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason,
        Instant expiresAt,
        @Size(max = 150, message = "externalFundingRef must not exceed 150 characters")
        String externalFundingRef,
        Boolean fundingConfirmed,
        UUID referenceId
) {
    public boolean isFundingConfirmed() {
        return Boolean.TRUE.equals(fundingConfirmed);
    }
}
