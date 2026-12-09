package com.meterflow.subscription.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request to cancel a subscription either immediately or at period end.
 */
public record CancelSubscriptionRequest(
        @NotNull(message = "timing is required")
        CancellationTiming timing,

        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
