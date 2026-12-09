package com.meterflow.subscription.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Request to upgrade, downgrade, change seats, or migrate an active subscription
 * immediately (with mid-cycle proration) or at the end of the current billing period.
 */
public record SubscriptionChangeRequest(
        @NotNull(message = "targetPlanVersionId is required")
        UUID targetPlanVersionId,

        @NotNull(message = "timing is required")
        ChangeTiming timing,

        @Min(value = 1, message = "targetSeatCount must be >= 1")
        Integer targetSeatCount,

        SubscriptionChangeType requestedChangeType,

        Instant effectiveAt,

        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
