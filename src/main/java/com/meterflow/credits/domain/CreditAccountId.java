package com.meterflow.credits.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Strongly-typed value object wrapping a customer credit account identifier.
 */
public record CreditAccountId(UUID value) {

    public CreditAccountId {
        Objects.requireNonNull(value, "CreditAccountId must not be null");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
