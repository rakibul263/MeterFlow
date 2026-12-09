package com.meterflow.invoicing.domain;

import java.util.Objects;

/**
 * Immutable human-readable organization-scoped invoice number (e.g. {@code INV-2026-000001}).
 */
public record InvoiceNumber(String value) {

    public InvoiceNumber {
        Objects.requireNonNull(value, "InvoiceNumber cannot be null");
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > 64) {
            throw new IllegalArgumentException("InvoiceNumber must be between 1 and 64 characters.");
        }
        value = trimmed;
    }

    public static InvoiceNumber format(String prefix, int year, long sequenceValue) {
        if (sequenceValue < 1) {
            throw new IllegalArgumentException("sequenceValue must be >= 1");
        }
        String safePrefix = (prefix == null || prefix.isBlank()) ? "INV" : prefix.trim().toUpperCase();
        return new InvoiceNumber(String.format("%s-%04d-%06d", safePrefix, year, sequenceValue));
    }
}
