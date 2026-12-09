package com.meterflow.credits.domain;

import java.util.Objects;

/**
 * Human-readable organization-scoped sequential credit note identifier (e.g. {@code CN-2026-000001}).
 */
public record CreditNoteNumber(String value) {

    public CreditNoteNumber {
        Objects.requireNonNull(value, "creditNoteNumber must not be null");
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > 64) {
            throw new CreditsException(
                    CreditsErrorCode.INVALID_CREDIT_NOTE_LINES,
                    "Credit note number must be between 1 and 64 characters."
            );
        }
        value = trimmed;
    }

    public static CreditNoteNumber format(String prefix, int utcYear, long sequenceValue) {
        String cleanPrefix = (prefix == null || prefix.isBlank()) ? "CN" : prefix.trim().toUpperCase();
        if (sequenceValue < 1) {
            throw new IllegalArgumentException("Sequence value must be >= 1");
        }
        return new CreditNoteNumber(String.format("%s-%04d-%06d", cleanPrefix, utcYear, sequenceValue));
    }

    @Override
    public String toString() {
        return value;
    }
}
