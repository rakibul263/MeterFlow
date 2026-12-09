package com.meterflow.payments.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Sanitizes payment method tokens and external provider metadata before persistence or logging.
 */
public final class TokenSanitizer {

    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "secret", "apikey", "api_key", "authorization", "cardnumber", "card_number",
            "cvv", "cvc", "pan", "pin", "password", "token", "paymentmethodtoken", "rawtoken"
    );

    private TokenSanitizer() {
    }

    public static String maskToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String trimmed = token.trim();
        if (trimmed.length() <= 6) {
            return "***" + trimmed.substring(Math.max(0, trimmed.length() - 2));
        }
        String prefix = trimmed.substring(0, Math.min(4, trimmed.length()));
        String suffix = trimmed.substring(trimmed.length() - 4);
        String masked = prefix + "****" + suffix;
        return masked.length() > 64 ? masked.substring(0, 64) : masked;
    }

    public static Map<String, Object> sanitizeMetadata(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isBlank()) {
                continue;
            }
            String lower = key.toLowerCase();
            if (SENSITIVE_KEYS.contains(lower) || lower.contains("secret") || lower.contains("card")
                    || lower.contains("cvv") || lower.contains("password")) {
                clean.put(key, "[REDACTED]");
            } else if (entry.getValue() != null) {
                clean.put(key, entry.getValue());
            }
        }
        return clean;
    }
}
