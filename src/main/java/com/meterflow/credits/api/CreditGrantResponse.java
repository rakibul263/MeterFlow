package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditGrantResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID creditAccountId,
        CreditGrantSourceType sourceType,
        CreditGrantCategory category,
        CurrencyCode currency,
        BigDecimal originalAmount,
        BigDecimal remainingAmount,
        BigDecimal expiredAmount,
        BigDecimal reversedAmount,
        Instant expiresAt,
        CreditGrantStatus status,
        String externalFundingRef,
        boolean externalConfirmed,
        UUID referenceId,
        String reason,
        String actorIdentity,
        Instant createdAt,
        Instant updatedAt
) {
}
