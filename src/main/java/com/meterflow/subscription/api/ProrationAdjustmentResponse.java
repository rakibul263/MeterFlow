package com.meterflow.subscription.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Detailed immutable proration adjustment record with full mathematical trace.
 */
public record ProrationAdjustmentResponse(
        UUID id,
        UUID organizationId,
        UUID subscriptionId,
        UUID subscriptionChangeId,
        UUID oldPlanVersionId,
        UUID newPlanVersionId,
        CurrencyCode currency,
        BigDecimal oldRecurringAmount,
        BigDecimal newRecurringAmount,
        Instant periodStart,
        Instant periodEnd,
        Instant effectiveAt,
        long remainingDurationSeconds,
        long totalDurationSeconds,
        BigDecimal prorationFraction,
        BigDecimal unusedOldValue,
        BigDecimal remainingNewValue,
        BigDecimal netAdjustmentAmount,
        String roundingMode,
        Instant calculatedAt,
        Map<String, Object> tracePayload
) {
}
