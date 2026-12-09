package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReconcileCreditAccountResponse(
        UUID creditAccountId,
        UUID organizationId,
        UUID customerId,
        CurrencyCode currency,
        BigDecimal projectedAvailableBalance,
        BigDecimal ledgerAvailableBalance,
        boolean reconciledMatch,
        int ledgerEntryCount,
        Instant reconciledAt
) {
}
