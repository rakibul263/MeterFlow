package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreditAppliedToInvoiceEvent(
        UUID applicationId,
        UUID creditAccountId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        CurrencyCode currency,
        BigDecimal appliedAmount,
        BigDecimal remainingInvoiceOutstanding,
        Instant appliedAt
) {
}
