package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentSucceededEvent(
        UUID eventId,
        UUID paymentId,
        UUID attemptId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        BigDecimal amountPaid,
        BigDecimal remainingInvoiceBalance,
        CurrencyCode currency,
        String providerReference,
        Instant succeededAt
) {
}
