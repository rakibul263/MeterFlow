package com.meterflow.invoicing.api;

import java.math.BigDecimal;

/**
 * Input line specification supplied to {@link TaxEstimationApi} for live-spend tax estimation.
 */
public record TaxableLineInput(
        InvoiceLineType lineType,
        String description,
        boolean taxable,
        BigDecimal grossAmount
) {
}
