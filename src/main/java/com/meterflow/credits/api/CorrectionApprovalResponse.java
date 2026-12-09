package com.meterflow.credits.api;

import java.time.Instant;
import java.util.UUID;

public record CorrectionApprovalResponse(
        UUID id,
        UUID correctionRequestId,
        CorrectionApprovalDecision decision,
        String actorIdentity,
        String comment,
        Instant decidedAt
) {
}
