package com.meterflow.invoicing.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Result of read-only tax estimation matching Phase 7 {@code TaxCalculator} semantics.
 */
public record TaxEstimateResponse(
        boolean taxDetermined,
        CurrencyCode currency,
        Instant referenceTimestamp,
        BigDecimal preTaxSubtotalAmount,
        BigDecimal estimatedTaxAmount,
        BigDecimal totalWithTaxAmount,
        List<EstimatedTaxLineResponse> taxLines,
        String determinationNote
) {
}
