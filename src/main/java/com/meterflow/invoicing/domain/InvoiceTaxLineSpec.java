package com.meterflow.invoicing.domain;

import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.shared.domain.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Historical tax/VAT calculation line capturing rule metadata and exact tax amount rounded once.
 */
public record InvoiceTaxLineSpec(
        UUID id,
        UUID taxRuleId,
        String taxRuleCodeSnapshot,
        String taxNameSnapshot,
        TaxType taxTypeSnapshot,
        BigDecimal ratePercentSnapshot,
        TaxCalculationMode calculationModeSnapshot,
        TaxCategoryScope applicableCategory,
        Money taxableBasisAmount,
        Money taxAmount,
        Instant effectiveAtUsed
) {
    public InvoiceTaxLineSpec {
        Objects.requireNonNull(id, "tax line id is required");
        Objects.requireNonNull(taxRuleId, "taxRuleId is required");
        Objects.requireNonNull(taxRuleCodeSnapshot, "taxRuleCodeSnapshot is required");
        Objects.requireNonNull(taxNameSnapshot, "taxNameSnapshot is required");
        Objects.requireNonNull(taxTypeSnapshot, "taxTypeSnapshot is required");
        Objects.requireNonNull(ratePercentSnapshot, "ratePercentSnapshot is required");
        Objects.requireNonNull(calculationModeSnapshot, "calculationModeSnapshot is required");
        Objects.requireNonNull(applicableCategory, "applicableCategory is required");
        Objects.requireNonNull(taxableBasisAmount, "taxableBasisAmount is required");
        Objects.requireNonNull(taxAmount, "taxAmount is required");
        Objects.requireNonNull(effectiveAtUsed, "effectiveAtUsed is required");
        taxableBasisAmount.validateCurrencyCompatibility(taxAmount);
        taxAmount.requireNonNegative();
    }
}
