package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditNoteFinalizedEvent(
        UUID creditNoteId,
        String creditNoteNumber,
        UUID organizationId,
        UUID customerId,
        UUID originalInvoiceId,
        CreditNoteSettlementType settlementType,
        CurrencyCode currency,
        BigDecimal subtotalAmount,
        BigDecimal taxAmount,
        BigDecimal totalAmount,
        Instant finalizedAt
) {
}
