package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Read projection of a persisted raw usage event for tenant traceability queries.
 */
public record UsageEventSummaryResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID metricId,
        String metricCodeSnapshot,
        UUID batchId,
        BigDecimal quantity,
        Instant eventTimestamp,
        Instant ingestedAt,
        String idempotencyKey,
        LateArrivalStatus lateArrivalStatus,
        ProcessingStatus processingStatus,
        Map<String, Object> properties,
        int schemaVersion
) {
}

