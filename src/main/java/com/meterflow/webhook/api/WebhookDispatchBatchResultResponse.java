package com.meterflow.webhook.api;

import java.time.Instant;

public record WebhookDispatchBatchResultResponse(
        int reclaimedStaleCount,
        int claimedCount,
        int succeededCount,
        int retryScheduledCount,
        int failedPermanentlyCount,
        int skippedCount,
        Instant executedAt
) {
}
