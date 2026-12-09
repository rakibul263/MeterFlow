package com.meterflow.catalogue.api;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Request triggering pricing calculation across Phase 4 aggregated usage for a customer window.
 */
public record CalculatePricingRequest(
        @NotNull(message = "customerId is required")
        UUID customerId,

        @NotNull(message = "pricingPlanVersionId is required")
        UUID pricingPlanVersionId,

        @NotNull(message = "granularity is required")
        WindowGranularity granularity,

        @NotNull(message = "windowStart is required")
        Instant windowStart,

        @NotNull(message = "windowEnd is required")
        Instant windowEnd,

        CurrencyCode expectedCurrency,

        Map<UUID, UUID> aggregationIdsByMetricId,

        Map<UUID, UUID> aggregationIdsByComponentId
) {
}
