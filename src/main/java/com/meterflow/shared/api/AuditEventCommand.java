package com.meterflow.shared.api;

import java.util.Map;
import java.util.UUID;

/**
 * Command object representing an immutable security or domain audit event.
 */
public record AuditEventCommand(
        UUID actorUserId,
        String actorRole,
        UUID organizationId,
        String action,
        String entityType,
        UUID entityId,
        Map<String, Object> metadata,
        String ipAddress
) {
}
