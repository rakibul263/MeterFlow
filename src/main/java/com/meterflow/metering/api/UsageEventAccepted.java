package com.meterflow.metering.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Asynchronous internal domain event published after accepted usage events commit via the outbox.
 */
public record UsageEventAccepted(
        UUID eventId,
        UUID organizationId,
        UUID customerId,
        UUID metricId,
        String metricCode,
        BigDecimal quantity,
        Instant eventTimestamp,
        Instant ingestedAt,
        LateArrivalStatus lateArrivalStatus,
        UUID batchId
) {
}

