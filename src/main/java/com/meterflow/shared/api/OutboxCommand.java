package com.meterflow.shared.api;

import java.util.Map;
import java.util.UUID;

/**
 * Command payload submitted to {@link OutboxWriter} inside an active business transaction.
 */
public record OutboxCommand(
        String aggregateType,
        UUID aggregateId,
        String eventType,
        Map<String, Object> payload
) {
}

