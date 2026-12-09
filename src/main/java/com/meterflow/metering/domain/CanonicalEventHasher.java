package com.meterflow.metering.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/**
 * Produces deterministic SHA-256 hashes over canonicalized usage event payloads
 * so idempotency key reuse with altered content is reliably flagged as a conflict.
 */
public final class CanonicalEventHasher {

    private CanonicalEventHasher() {
    }

    public static String computeHash(
            UUID organizationId,
            UUID customerId,
            String normalizedMetricCode,
            BigDecimal normalizedQuantity,
            Instant eventTimestamp,
            Map<String, Object> canonicalSortedProperties
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            updateLengthPrefixed(digest, organizationId.toString());
            updateLengthPrefixed(digest, customerId.toString());
            updateLengthPrefixed(digest, normalizedMetricCode);
            BigDecimal canonicalQty = normalizedQuantity.compareTo(BigDecimal.ZERO) == 0
                    ? BigDecimal.ZERO
                    : normalizedQuantity.stripTrailingZeros();
            updateLengthPrefixed(digest, canonicalQty.toPlainString());
            updateLengthPrefixed(digest, eventTimestamp.truncatedTo(ChronoUnit.MICROS).toString());

            digest.update((byte) '{');
            if (canonicalSortedProperties != null) {
                for (Map.Entry<String, Object> entry : canonicalSortedProperties.entrySet()) {
                    updateLengthPrefixed(digest, entry.getKey());
                    Object val = entry.getValue();
                    if (val instanceof BigDecimal bd) {
                        BigDecimal norm = bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
                        updateLengthPrefixed(digest, "N:" + norm.toPlainString());
                    } else if (val instanceof Boolean b) {
                        updateLengthPrefixed(digest, "B:" + b);
                    } else {
                        updateLengthPrefixed(digest, "S:" + val);
                    }
                }
            }
            digest.update((byte) '}');
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static void updateLengthPrefixed(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int len = bytes.length;
        digest.update((byte) (len >>> 24));
        digest.update((byte) (len >>> 16));
        digest.update((byte) (len >>> 8));
        digest.update((byte) len);
        digest.update(bytes);
    }
}

