package com.meterflow.credits.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record LateEventAdjustmentRecordedEvent(
        UUID adjustmentId,
        UUID organizationId,
        UUID customerId,
        UUID originalInvoiceId,
        CurrencyCode currency,
        LateEventAdjustmentDirection direction,
        BigDecimal netSubtotalDelta,
        BigDecimal taxDelta,
        BigDecimal netTotalDelta,
        Instant detectedAt
) {
}
