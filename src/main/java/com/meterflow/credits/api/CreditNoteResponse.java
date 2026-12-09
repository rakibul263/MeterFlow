package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreditNoteResponse(
        UUID id,
        String creditNoteNumber,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID correctionRequestId,
        CurrencyCode currency,
        CreditNoteSettlementType settlementType,
        CreditNoteStatus status,
        BigDecimal subtotalAmount,
        BigDecimal taxAmount,
        BigDecimal totalAmount,
        String reason,
        String createdByIdentity,
        String approvedByIdentity,
        Instant approvedAt,
        Instant finalizedAt,
        UUID creditGrantId,
        UUID ledgerEntryId,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<CreditNoteLineResponse> lines
) {
}
