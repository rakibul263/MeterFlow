package com.meterflow.payments.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record DunningHistoryResponse(
        UUID id,
        UUID dunningRecordId,
        String eventType,
        String fromState,
        String toState,
        Integer retryDayOffset,
        UUID paymentId,
        UUID attemptId,
        UUID actorUserId,
        String actorIdentity,
        String reason,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
