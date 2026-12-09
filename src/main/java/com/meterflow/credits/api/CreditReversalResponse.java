package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditReversalResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID creditAccountId,
        CreditReversalTargetType targetType,
        UUID targetId,
        BigDecimal reversalAmount,
        CurrencyCode currency,
        UUID ledgerEntryId,
        String reason,
        String actorIdentity,
        Instant reversedAt
) {
}
