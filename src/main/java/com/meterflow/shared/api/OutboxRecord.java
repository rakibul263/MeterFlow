package com.meterflow.shared.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Claimed outbox record leased by an asynchronous relay worker.
 */
public record OutboxRecord(
        UUID id,
        String aggregateType,
        UUID aggregateId,
        String eventType,
        Map<String, Object> payload,
        String correlationId,
        int retryCount,
        Instant createdAt
) {
}

