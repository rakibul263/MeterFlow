package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InvoiceCreditSummaryResponse(
        UUID invoiceId,
        UUID organizationId,
        UUID customerId,
        CurrencyCode currency,
        BigDecimal invoiceSubtotalAmount,
        BigDecimal invoiceTaxTotalAmount,
        BigDecimal invoiceGrandTotalAmount,
        BigDecimal appliedCreditTotalAmount,
        BigDecimal creditNoteSubtotalAmount,
        BigDecimal creditNoteTaxAmount,
        BigDecimal creditNoteTotalAmount,
        BigDecimal receivableReductionCreditNoteAmount,
        BigDecimal remainingOutstandingAmount,
        BigDecimal remainingCorrectableAmount,
        Instant updatedAt
) {
}
