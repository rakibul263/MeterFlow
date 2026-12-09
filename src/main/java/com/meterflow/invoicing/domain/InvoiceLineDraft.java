package com.meterflow.invoicing.domain;

import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable draft invoice line holding pricing, usage aggregation, or proration provenance.
 */
public record InvoiceLineDraft(
        UUID id,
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
        Money grossAmount,
        boolean taxable,
        Money taxAmount,
        Money netAmount,
        Map<String, Object> calculationMetadata
) {
    public InvoiceLineDraft {
        Objects.requireNonNull(id, "line id is required");
        Objects.requireNonNull(lineType, "lineType is required");
        Objects.requireNonNull(description, "description is required");
        Objects.requireNonNull(grossAmount, "grossAmount is required");
        Objects.requireNonNull(taxAmount, "taxAmount is required");
        Objects.requireNonNull(netAmount, "netAmount is required");
        grossAmount.validateCurrencyCompatibility(taxAmount);
        grossAmount.validateCurrencyCompatibility(netAmount);
        if (lineNumber < 1) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Invoice lineNumber must be >= 1."
            );
        }
        calculationMetadata = calculationMetadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(calculationMetadata));
    }
}
