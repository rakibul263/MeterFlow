package com.meterflow.payments.api;

import java.time.Instant;
import java.util.UUID;

public record PaymentRetryResponse(
        UUID id,
        UUID dunningRecordId,
        UUID paymentId,
        UUID invoiceId,
        int retryDayOffset,
        Instant scheduledAt,
        PaymentRetryStatus status,
        Instant claimedAt,
        Instant executedAt,
        UUID attemptId,
        String failureCode,
        String failureReason
) {
}
