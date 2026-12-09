package com.meterflow.livespend.api;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Status of an individual threshold marker (e.g., 50%, 80%, 100%) on a budget for the current period.
 */
public record BudgetThresholdProgressResponse(
        int thresholdPercent,
        boolean triggered,
        Instant triggeredAt,
        BigDecimal consumptionPercentageAtTrigger
) {
}
