package com.meterflow.subscription.api;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/**
 * Request to provision a customer subscription bound to an immutable PUBLISHED plan version.
 */
public record CreateSubscriptionRequest(
        @NotNull(message = "customerId is required")
        UUID customerId,

        @NotNull(message = "pricingPlanVersionId is required")
        UUID pricingPlanVersionId,

        @Min(value = 1, message = "seatCount must be >= 1")
        Integer seatCount,

        Instant startAt,

        Boolean startPending,

        Boolean startTrial,

        @Valid
        TrialConfigRequest trialConfig,

        CurrencyCode expectedCurrency
) {
    public int resolvedSeatCount() {
        return seatCount != null ? seatCount : 1;
    }

    public boolean isStartPending() {
        return Boolean.TRUE.equals(startPending);
    }

    public boolean isStartTrial() {
        return Boolean.TRUE.equals(startTrial);
    }
}
