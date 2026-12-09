package com.meterflow.credits.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record CreditNoteLineRequest(
        UUID originalInvoiceLineId,
        @NotBlank(message = "description is required")
        @Size(max = 300, message = "description must not exceed 300 characters")
        String description,
        BigDecimal quantity,
        @NotNull(message = "subtotalAmount is required")
        @DecimalMin(value = "0.01", message = "subtotalAmount must be strictly positive")
        BigDecimal subtotalAmount,
        @DecimalMin(value = "0.00", message = "explicitTaxAmount must not be negative")
        BigDecimal explicitTaxAmount,
        Boolean includeHistoricalTax
) {
    public boolean isIncludeHistoricalTax() {
        return Boolean.TRUE.equals(includeHistoricalTax);
    }
}
