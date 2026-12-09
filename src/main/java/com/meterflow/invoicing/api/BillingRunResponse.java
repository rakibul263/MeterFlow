package com.meterflow.invoicing.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Execution summary of an orchestrated Spring Batch billing run.
 */
public record BillingRunResponse(
        UUID id,
        UUID organizationId,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        Instant cutoffTimestamp,
        UUID targetCustomerId,
        UUID targetSubscriptionId,
        boolean autoFinalize,
        Long springBatchJobExecutionId,
        BillingRunStatus status,
        int totalEligible,
        int processedCount,
        int succeededCount,
        int failedCount,
        int draftInvoicesCreated,
        int finalizedInvoicesCreated,
        String errorSummary,
        String requestedBy,
        Instant startedAt,
        Instant completedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
