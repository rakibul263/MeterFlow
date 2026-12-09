package com.meterflow.credits.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ReverseCreditOperationRequest(
        @DecimalMin(value = "0.01", message = "reversalAmount must be strictly positive when specified")
        BigDecimal reversalAmount,
        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
