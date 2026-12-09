package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record LateEventAdjustmentResponse(
        UUID id,
        UUID organizationId,
        UUID customerId,
        UUID subscriptionId,
        UUID subscriptionPeriodId,
        UUID originalInvoiceId,
        UUID originalPricingPlanVersionId,
        UUID originalPricingCalculationId,
        UUID resultingPricingCalculationId,
        String aggregationRevisionSignature,
        CurrencyCode currency,
        BigDecimal originalSubtotal,
        BigDecimal recalculatedSubtotal,
        BigDecimal netSubtotalDelta,
        BigDecimal taxDelta,
        BigDecimal netTotalDelta,
        LateEventAdjustmentDirection adjustmentDirection,
        LateEventAdjustmentStatus status,
        UUID resultingCreditNoteId,
        Map<String, Object> evidencePayload,
        Instant detectedAt,
        Instant settledAt
) {
}
