package com.meterflow.invoicing.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Half-open UTC billing window {@code [startInclusive, endExclusive)} sourced from subscription periods.
 */
public record BillingPeriod(Instant startInclusive, Instant endExclusive) {

    public BillingPeriod {
        Objects.requireNonNull(startInclusive, "startInclusive is required");
        Objects.requireNonNull(endExclusive, "endExclusive is required");
        if (!endExclusive.isAfter(startInclusive)) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Billing period end must be strictly after period start."
            );
        }
    }
}
