package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditReversedEvent(
        UUID reversalId,
        UUID organizationId,
        UUID customerId,
        CreditReversalTargetType targetType,
        UUID targetId,
        CurrencyCode currency,
        BigDecimal reversalAmount,
        Instant reversedAt
) {
}
