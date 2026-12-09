package com.meterflow.metering.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Exported query contract for downstream billing and simulation modules (Phases 5-11).
 */
public interface UsageAggregationQueryApi {

    Optional<UsageAggregationResponse> findAggregation(
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd
    );

    Optional<UsageAggregationResponse> findAggregationById(
            UUID organizationId,
            UUID aggregationId
    );

    UsageAggregationResponse recomputeWindow(
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            AggregationWindow window
    );
}
