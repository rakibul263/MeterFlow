package com.meterflow.subscription.api;

import jakarta.validation.constraints.Size;

/**
 * Request to pause an active subscription.
 */
public record PauseSubscriptionRequest(
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
