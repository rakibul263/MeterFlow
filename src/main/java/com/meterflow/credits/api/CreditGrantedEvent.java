package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditGrantedEvent(
        UUID grantId,
        UUID creditAccountId,
        UUID organizationId,
        UUID customerId,
        CreditGrantSourceType sourceType,
        CreditGrantCategory category,
        CurrencyCode currency,
        BigDecimal amount,
        Instant expiresAt,
        Instant grantedAt
) {
}
