package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentFailedEvent(
        UUID eventId,
        UUID paymentId,
        UUID attemptId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        BigDecimal amountAttempted,
        CurrencyCode currency,
        int attemptNumber,
        Integer retryDayOffset,
        String failureCode,
        String failureReason,
        Instant failedAt
) {
}
