package com.meterflow.customer.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Generates and normalizes URL-safe unique organization slugs.
 */
public final class SlugGenerator {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern EDGE_HYPHENS = Pattern.compile("^-+|-+$");

    private SlugGenerator() {
    }

    public static String fromName(String name) {
        if (name == null || name.isBlank()) {
            return "org";
        }
        String decomposed = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        String hyphenated = NON_ALNUM.matcher(decomposed).replaceAll("-");
        String trimmed = EDGE_HYPHENS.matcher(hyphenated).replaceAll("");
        if (trimmed.isEmpty()) {
            return "org";
        }
        return trimmed.length() > 80 ? trimmed.substring(0, 80) : trimmed;
    }

    public static String normalizeExplicit(String slug) {
        if (slug == null || slug.isBlank()) {
            throw new IllegalArgumentException("Slug must not be blank");
        }
        String normalized = slug.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("^[a-z0-9]+(?:-[a-z0-9]+)*$") || normalized.length() > 120) {
            throw new IllegalArgumentException("Slug must contain lowercase letters, numbers, and hyphens only");
        }
        return normalized;
    }
}
