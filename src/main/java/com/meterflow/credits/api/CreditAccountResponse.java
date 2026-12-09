package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditAccountResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        CurrencyCode currency,
        CreditAccountStatus status,
        BigDecimal availableBalanceAmount,
        BigDecimal grantedTotalAmount,
        BigDecimal purchasedTotalAmount,
        BigDecimal appliedTotalAmount,
        BigDecimal reversedTotalAmount,
        BigDecimal expiredTotalAmount,
        BigDecimal adjustedTotalAmount,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
