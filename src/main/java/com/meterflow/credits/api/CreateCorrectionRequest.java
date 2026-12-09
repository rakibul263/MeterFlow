package com.meterflow.credits.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CreateCorrectionRequest(
        @NotNull(message = "invoiceId is required")
        UUID invoiceId,
        UUID disputeId,
        List<UUID> targetLineIds,
        @NotNull(message = "settlementType is required")
        CreditNoteSettlementType settlementType,
        @NotNull(message = "proposedSubtotalAmount is required")
        @DecimalMin(value = "0.01", message = "proposedSubtotalAmount must be strictly positive")
        BigDecimal proposedSubtotalAmount,
        @DecimalMin(value = "0.00", message = "proposedTaxAmount must not be negative")
        BigDecimal proposedTaxAmount,
        Boolean includeHistoricalTax,
        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason,
        Map<String, Object> supportingEvidence
) {
    public boolean isIncludeHistoricalTax() {
        return Boolean.TRUE.equals(includeHistoricalTax);
    }
}
