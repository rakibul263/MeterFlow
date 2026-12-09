package com.meterflow.credits.api;

import java.time.Instant;
import java.util.UUID;

public record DisputeResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        UUID invoiceLineId,
        DisputeCategory category,
        DisputeStatus status,
        String customerExplanation,
        String internalNotes,
        String openedByIdentity,
        UUID assignedReviewerUserId,
        String assignedReviewerIdentity,
        String resolutionOutcome,
        String resolvedByIdentity,
        Instant resolvedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
