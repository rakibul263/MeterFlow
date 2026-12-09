package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditApplicationResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID creditAccountId,
        UUID invoiceId,
        CurrencyCode currency,
        BigDecimal appliedAmount,
        BigDecimal reversedAmount,
        CreditApplicationStatus status,
        UUID ledgerEntryId,
        String reason,
        String actorIdentity,
        Instant appliedAt,
        BigDecimal remainingInvoiceOutstanding
) {
}
