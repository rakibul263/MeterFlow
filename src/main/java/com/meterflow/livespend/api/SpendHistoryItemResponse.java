package com.meterflow.livespend.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Historical billing period spend item (either a finalized Phase 7 invoice or a period estimate snapshot).
 */
public record SpendHistoryItemResponse(
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        CurrencyCode currency,
        UUID pricingPlanVersionId,
        String planCode,
        int versionNumber,
        String sourceRecordType,
        boolean estimate,
        UUID invoiceId,
        String invoiceNumber,
        BigDecimal preTaxAmount,
        BigDecimal taxAmount,
        BigDecimal totalBeforeCredits,
        BigDecimal eligibleOrAppliedCredits,
        BigDecimal amountDue,
        Instant recordedAt
) {
}
