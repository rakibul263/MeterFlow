package com.meterflow.reporting.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Summary entry for a tracked organization customer derived from real subscriptions, invoices, credits, and usage.
 */
public record CustomerDirectoryItemResponse(
        UUID customerId,
        long activeSubscriptionCount,
        long totalSubscriptionCount,
        long invoiceCount,
        String paymentStanding,
        Map<CurrencyCode, BigDecimal> outstandingAmountByCurrency,
        Map<CurrencyCode, BigDecimal> availableCreditByCurrency,
        Instant lastActivityAt
) {
}
