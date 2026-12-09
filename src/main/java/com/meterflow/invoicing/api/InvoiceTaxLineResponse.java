package com.meterflow.invoicing.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Immutable historical tax/VAT rule snapshot preserved on an invoice.
 */
public record InvoiceTaxLineResponse(
        UUID id,
        UUID taxRuleId,
        String taxRuleCode,
        String taxName,
        TaxType taxType,
        BigDecimal ratePercent,
        TaxCalculationMode calculationMode,
        TaxCategoryScope applicableCategory,
        BigDecimal taxableBasisAmount,
        BigDecimal taxAmount,
        CurrencyCode currency,
        Instant effectiveAtUsed
) {
}
