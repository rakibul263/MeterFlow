package com.meterflow.identity.domain;

import java.util.Locale;

/**
 * Normalizes user email identifiers before lookup and persistence.
 */
public final class EmailNormalizer {

    private EmailNormalizer() {
    }

    public static String normalize(String rawEmail) {
        if (rawEmail == null) {
            throw new IllegalArgumentException("Email must not be null");
        }
        String normalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Email must not be blank");
        }
        return normalized;
    }
}
