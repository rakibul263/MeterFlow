package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Traceability entry linking an aggregation result back to an individual raw usage event.
 */
public record TracedSourceEventResponse(
        UUID eventId,
        UUID customerId,
        String metricCodeSnapshot,
        BigDecimal quantity,
        Instant eventTimestamp,
        Instant ingestedAt,
        ContributionStatus contributionStatus,
        BigDecimal contributedValue,
        LateArrivalStatus lateArrivalStatus,
        long appliedAtRevision
) {
}
