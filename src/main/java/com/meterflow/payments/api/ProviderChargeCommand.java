package com.meterflow.payments.api;

import com.meterflow.shared.domain.Money;

import java.time.Instant;
import java.util.UUID;

/**
 * Provider-agnostic charge request submitted outside any long-running database transaction.
 */
public record ProviderChargeCommand(
        UUID paymentId,
        UUID attemptId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        Money amount,
        String paymentMethodToken,
        String idempotencyKey,
        int attemptNumber,
        Integer retryDayOffset,
        Instant initiatedAt
) {
}
