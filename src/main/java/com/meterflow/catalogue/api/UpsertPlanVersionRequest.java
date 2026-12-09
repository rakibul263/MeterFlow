package com.meterflow.catalogue.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;

/**
 * Request to create or update a DRAFT pricing plan version and its charge components.
 */
public record UpsertPlanVersionRequest(
        @NotNull(message = "billingCycle is required")
        BillingCycle billingCycle,

        Instant effectiveFrom,

        @Valid
        MinimumCommitmentRequest planMinimumCommitment,

        @Valid
        List<PricingComponentRequest> components
) {
}
