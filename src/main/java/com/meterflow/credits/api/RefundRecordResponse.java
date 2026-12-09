package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RefundRecordResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID creditNoteId,
        CurrencyCode currency,
        BigDecimal refundAmount,
        RefundRecordStatus status,
        UUID ledgerEntryId,
        String reason,
        String actorIdentity,
        Instant createdAt
) {
}
