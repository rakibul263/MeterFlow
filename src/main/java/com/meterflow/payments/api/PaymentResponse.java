package com.meterflow.payments.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID subscriptionId,
        CurrencyCode currency,
        BigDecimal amount,
        PaymentStatus status,
        String providerName,
        String providerPaymentRef,
        String paymentMethodTokenMasked,
        PaymentInitiationSource initiationSource,
        String idempotencyKey,
        int attemptCount,
        String failureCode,
        String failureReason,
        Instant initiatedAt,
        Instant completedAt,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<PaymentAttemptResponse> attempts
) {
}
