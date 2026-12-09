package com.meterflow.invoicing.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Traceable line item attached to a DRAFT or FINALIZED invoice.
 */
public record InvoiceLineResponse(
        UUID id,
        UUID invoiceId,
        int lineNumber,
        InvoiceLineType lineType,
        String description,
        UUID metricId,
        String metricCode,
        UUID pricingComponentId,
        UUID pricingPlanVersionId,
        UUID pricingCalculationId,
        UUID pricingCalculationLineId,
        UUID usageAggregationId,
        Long usageAggregationRevision,
        UUID prorationAdjustmentId,
        BigDecimal quantity,
        BigDecimal freeAllowanceDeducted,
        BigDecimal billableQuantity,
        BigDecimal unitPrice,
        BigDecimal grossAmount,
        boolean taxable,
        BigDecimal taxAmount,
        BigDecimal netAmount,
        CurrencyCode currency,
        Map<String, Object> calculationMetadata
) {
    public InvoiceLineResponse {
        calculationMetadata = calculationMetadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(calculationMetadata));
    }
}
