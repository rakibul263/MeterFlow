package com.meterflow.payments.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record PaymentAttemptResponse(
        UUID id,
        UUID paymentId,
        int attemptNumber,
        PaymentAttemptTriggerSource triggerSource,
        UUID dunningRetryId,
        String providerName,
        String providerReference,
        PaymentAttemptStatus status,
        String failureCode,
        String failureDescription,
        Map<String, Object> providerMetadata,
        Integer durationMs,
        Instant initiatedAt,
        Instant completedAt
) {
}
