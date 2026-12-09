package com.meterflow.simulation.api;

import com.meterflow.metering.api.WindowGranularity;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Administrative dry-run simulation request selecting a customer, historical period or finalized invoice,
 * and an immutable alternative pricing plan version. Arbitrary pricing mutations are rejected.
 */
public record CreatePricingSimulationRequest(
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        UUID originalInvoiceId,
        UUID alternativePricingPlanId,
        @NotNull(message = "alternativePricingPlanVersionId is required")
        UUID alternativePricingPlanVersionId,
        Instant windowStart,
        Instant windowEnd,
        WindowGranularity granularity,
        Boolean includeTaxComparison,
        @Size(max = 500, message = "Notes must not exceed 500 characters")
        String notes
) {
}
