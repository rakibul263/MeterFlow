package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record CreditLedgerEntryResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID creditAccountId,
        CreditLedgerTransactionType transactionType,
        BigDecimal amount,
        BigDecimal signedWalletDelta,
        BigDecimal balanceAfter,
        CurrencyCode currency,
        String referenceType,
        UUID referenceId,
        UUID reversalOfEntryId,
        String description,
        String actorIdentity,
        Instant effectiveAt,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
