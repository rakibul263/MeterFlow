package com.meterflow.catalogue.api;

import com.meterflow.metering.api.AggregationType;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Normalized aggregated usage input resolved through Phase 4 contracts for a metered component.
 */
public record ResolvedUsageInput(
        UUID metricId,
        String metricCode,
        UUID aggregationId,
        Long aggregationRevision,
        AggregationType aggregationType,
        BigDecimal quantity
) {
}
