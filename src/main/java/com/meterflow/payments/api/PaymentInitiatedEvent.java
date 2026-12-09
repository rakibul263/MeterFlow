package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentInitiatedEvent(
        UUID eventId,
        UUID paymentId,
        UUID attemptId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        BigDecimal amount,
        CurrencyCode currency,
        PaymentInitiationSource initiationSource,
        Instant initiatedAt
) {
}
