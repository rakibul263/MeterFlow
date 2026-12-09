package com.meterflow.metering.api;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/**
 * Request triggering a controlled window recomputation or reconciliation run.
 */
public record RecomputeAggregationRequest(
        @NotNull(message = "customerId is required")
        UUID customerId,

        @NotNull(message = "metricId is required")
        UUID metricId,

        @NotNull(message = "granularity is required")
        WindowGranularity granularity,

        @NotNull(message = "windowStart is required")
        Instant windowStart,

        @NotNull(message = "windowEnd is required")
        Instant windowEnd,

        Boolean reconcileOnly,

        Boolean applyCorrectionsOnMismatch
) {

    public boolean isReconcileOnly() {
        return Boolean.TRUE.equals(reconcileOnly);
    }

    public boolean isApplyCorrectionsOnMismatch() {
        return Boolean.TRUE.equals(applyCorrectionsOnMismatch);
    }
}
