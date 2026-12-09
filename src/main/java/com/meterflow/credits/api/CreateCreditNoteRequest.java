package com.meterflow.credits.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateCreditNoteRequest(
        @NotNull(message = "settlementType is required")
        CreditNoteSettlementType settlementType,
        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason,
        @NotEmpty(message = "At least one credit note line is required")
        @Valid
        List<CreditNoteLineRequest> lines,
        Boolean submitImmediately
) {
    public boolean isSubmitImmediately() {
        return Boolean.TRUE.equals(submitImmediately);
    }
}
