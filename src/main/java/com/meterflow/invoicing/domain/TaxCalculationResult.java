package com.meterflow.invoicing.domain;

import com.meterflow.shared.domain.Money;

import java.util.List;
import java.util.Objects;

/**
 * Output of pure tax calculation across effective-dated rules.
 */
public record TaxCalculationResult(
        Money totalExclusiveTax,
        Money totalInclusiveExtractedTax,
        Money totalTaxAmount,
        List<InvoiceTaxLineSpec> taxLines
) {
    public TaxCalculationResult {
        Objects.requireNonNull(totalExclusiveTax, "totalExclusiveTax is required");
        Objects.requireNonNull(totalInclusiveExtractedTax, "totalInclusiveExtractedTax is required");
        Objects.requireNonNull(totalTaxAmount, "totalTaxAmount is required");
        taxExclusiveAndTotalConsistent(totalExclusiveTax, totalInclusiveExtractedTax, totalTaxAmount);
        taxLines = taxLines == null ? List.of() : List.copyOf(taxLines);
    }

    private static void taxExclusiveAndTotalConsistent(
            Money exclusive,
            Money inclusive,
            Money total
    ) {
        exclusive.validateCurrencyCompatibility(inclusive);
        exclusive.validateCurrencyCompatibility(total);
        if (exclusive.add(inclusive).compareTo(total) != 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "TaxCalculationResult total mismatch."
            );
        }
    }
}
