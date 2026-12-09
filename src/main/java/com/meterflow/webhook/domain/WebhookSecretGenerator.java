package com.meterflow.webhook.domain;

import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Generates high-entropy signing secrets prefixed with {@code whsec_} suitable for HMAC-SHA256 verification.
 */
public final class WebhookSecretGenerator {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String PREFIX = "whsec_";

    private WebhookSecretGenerator() {
    }

    public static String generateSecret() {
        byte[] randomBytes = new byte[24];
        SECURE_RANDOM.nextBytes(randomBytes);
        return PREFIX + HexFormat.of().formatHex(randomBytes);
    }

    public static String extractPrefix(String secret) {
        if (secret == null || secret.isBlank()) {
            return "";
        }
        int len = Math.min(12, secret.length());
        return secret.substring(0, len);
    }
}
