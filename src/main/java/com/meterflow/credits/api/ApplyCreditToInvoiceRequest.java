package com.meterflow.credits.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ApplyCreditToInvoiceRequest(
        @DecimalMin(value = "0.01", message = "requestedAmount must be strictly positive when provided")
        BigDecimal requestedAmount,
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
