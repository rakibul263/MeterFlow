package com.meterflow.credits.api;

import java.time.Instant;

public record CreditExpirationBatchResult(
        Instant evaluatedAt,
        int expiredCount,
        int skippedOrRaceLostCount
) {
}
