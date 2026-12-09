package com.meterflow.subscription.api;

/**
 * Outcome summary from a bounded background lifecycle processing pass.
 */
public record SubscriptionLifecycleBatchResult(
        int trialsConverted,
        int trialsExpired,
        int periodsRenewed,
        int scheduledChangesApplied,
        int scheduledCancellationsExecuted,
        int failures
) {
}
