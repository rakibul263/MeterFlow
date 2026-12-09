package com.meterflow.metering.domain;

import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Lightweight immutable projection of a persisted usage event consumed by aggregation algorithms.
 */
public record AggregatableUsageRecord(
        UUID eventId,
        UUID organizationId,
        UUID customerId,
        UUID metricId,
        String metricCodeSnapshot,
        BigDecimal quantity,
        Instant eventTimestamp,
        Instant ingestedAt,
        Map<String, Object> properties,
        LateArrivalStatus lateArrivalStatus,
        ProcessingStatus processingStatus
) {
}
