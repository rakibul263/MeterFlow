package com.meterflow.payments.api;

import java.time.Instant;

public record DunningBatchResultResponse(
        int candidateCount,
        int executedCount,
        int recoveredCount,
        int failedRetryCount,
        int suspendedCount,
        int skippedOrSettledCount,
        Instant executedAt
) {
}
