package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record TransitionCreditAccountStatusRequest(
        @NotNull(message = "currency is required")
        CurrencyCode currency,
        @NotNull(message = "targetStatus is required")
        CreditAccountStatus targetStatus,
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
