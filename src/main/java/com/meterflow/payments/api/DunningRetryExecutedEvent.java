package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record DunningRetryExecutedEvent(
        UUID eventId,
        UUID dunningRecordId,
        UUID retryId,
        UUID attemptId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        UUID paymentId,
        int retryDayOffset,
        boolean succeeded,
        String outcomeCode,
        BigDecimal amountAttempted,
        CurrencyCode currency,
        Instant executedAt
) {
}
