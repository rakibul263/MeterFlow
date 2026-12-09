package com.meterflow.credits.api;

import jakarta.validation.constraints.Size;

public record SettleLateEventAdjustmentRequest(
        CreditNoteSettlementType settlementType,
        Boolean autoFinalizeCreditNote,
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
    public boolean isAutoFinalizeCreditNote() {
        return Boolean.TRUE.equals(autoFinalizeCreditNote);
    }
}
