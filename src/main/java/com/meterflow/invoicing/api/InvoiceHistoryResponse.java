package com.meterflow.invoicing.api;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Audit history entry tracking invoice creation, recalculation, and finalization.
 */
public record InvoiceHistoryResponse(
        UUID id,
        UUID organizationId,
        UUID invoiceId,
        InvoiceHistoryEventType eventType,
        InvoiceStatus fromStatus,
        InvoiceStatus toStatus,
        UUID actorUserId,
        String actorIdentity,
        String reason,
        Map<String, Object> metadata,
        Instant createdAt
) {
    public InvoiceHistoryResponse {
        metadata = metadata == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }
}
