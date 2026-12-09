package com.meterflow.invoicing.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Strongly-typed identifier wrapper for an Invoice aggregate.
 */
public record InvoiceId(UUID value) {
    public InvoiceId {
        Objects.requireNonNull(value, "InvoiceId cannot be null");
    }
}
