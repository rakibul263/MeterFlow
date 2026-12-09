package com.meterflow.invoicing.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Estimated tax line computed against active effective-dated organization tax rules.
 */
public record EstimatedTaxLineResponse(
        UUID taxRuleId,
        String taxRuleCode,
        String taxName,
        TaxType taxType,
        BigDecimal ratePercent,
        TaxCalculationMode calculationMode,
        TaxCategoryScope appliesToCategory,
        BigDecimal taxableBasisAmount,
        BigDecimal taxAmount
) {
}
