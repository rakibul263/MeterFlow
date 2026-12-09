package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditExpiredEvent(
        UUID expirationId,
        UUID grantId,
        UUID creditAccountId,
        UUID organizationId,
        UUID customerId,
        CurrencyCode currency,
        BigDecimal expiredAmount,
        Instant expiredAt
) {
}
