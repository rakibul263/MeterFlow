package com.meterflow.invoicing.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Individual subscription period staging & execution item within a billing run.
 */
public record BillingRunItemResponse(
        UUID id,
        UUID billingRunId,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        UUID pricingPlanVersionId,
        Instant periodStart,
        Instant periodEnd,
        int partitionId,
        BillingRunItemStatus status,
        int attemptCount,
        UUID invoiceId,
        String errorCode,
        String errorMessage,
        Instant processedAt
) {
}
