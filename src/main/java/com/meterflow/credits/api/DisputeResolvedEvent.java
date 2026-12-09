package com.meterflow.credits.api;

import java.time.Instant;
import java.util.UUID;

public record DisputeResolvedEvent(
        UUID disputeId,
        UUID organizationId,
        UUID customerId,
        UUID invoiceId,
        DisputeStatus finalStatus,
        String resolutionOutcome,
        Instant resolvedAt
) {
}
