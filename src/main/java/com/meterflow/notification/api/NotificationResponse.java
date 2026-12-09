package com.meterflow.notification.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID sourceEventId,
        String eventType,
        String channel,
        String title,
        String message,
        Map<String, Object> payload,
        String status,
        Instant readAt,
        Instant createdAt
) {
}
