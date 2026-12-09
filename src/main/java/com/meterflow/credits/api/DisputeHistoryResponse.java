package com.meterflow.credits.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record DisputeHistoryResponse(
        UUID id,
        UUID organizationId,
        UUID disputeId,
        String eventType,
        DisputeStatus fromStatus,
        DisputeStatus toStatus,
        String actorIdentity,
        String reason,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
