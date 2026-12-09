package com.meterflow.invoicing.domain;

import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;

import java.util.Objects;

/**
 * Validated monetary summary enforcing single-currency and reconciliation invariants on an invoice.
 */
public record InvoiceTotals(
        Money subtotal,
        Money discountTotal,
        Money taxTotal,
        Money grandTotal
) {
    public InvoiceTotals {
        Objects.requireNonNull(subtotal, "subtotal is required");
        Objects.requireNonNull(discountTotal, "discountTotal is required");
        Objects.requireNonNull(taxTotal, "taxTotal is required");
        Objects.requireNonNull(grandTotal, "grandTotal is required");

        CurrencyCode currency = subtotal.currency();
        discountTotal.validateCurrencyCompatibility(currency);
        taxTotal.validateCurrencyCompatibility(currency);
        grandTotal.validateCurrencyCompatibility(currency);

        discountTotal.requireNonNegative();
        taxTotal.requireNonNegative();

        Money expectedGrand = subtotal.subtract(discountTotal).add(taxTotal);
        if (expectedGrand.compareTo(grandTotal) != 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Invoice grand total mismatch: expected " + expectedGrand.amount() + " but got " + grandTotal.amount()
            );
        }
    }

    public CurrencyCode currency() {
        return subtotal.currency();
    }
}
