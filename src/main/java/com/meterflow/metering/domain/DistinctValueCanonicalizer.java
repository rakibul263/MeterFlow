package com.meterflow.metering.domain;

import com.meterflow.metering.api.PropertyDataType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Type-aware canonicalizer for {@code UNIQUE_COUNT} property values preventing cross-type collisions
 * (for example, string {@code "123"} vs numeric {@code 123}, or string {@code "true"} vs boolean {@code true}).
 */
public final class DistinctValueCanonicalizer {

    private DistinctValueCanonicalizer() {
    }

    public static Optional<CanonicalDistinctKey> canonicalize(Object rawValue) {
        if (rawValue == null) {
            return Optional.empty();
        }
        if (rawValue instanceof Boolean b) {
            String rawText = b.toString();
            return Optional.of(new CanonicalDistinctKey(PropertyDataType.BOOLEAN, rawText, sha256("B:" + rawText)));
        }
        BigDecimal num = MetricFilterEvaluator.toBigDecimalOrNull(rawValue);
        if (num != null) {
            String canonicalNum = (num.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : num.stripTrailingZeros())
                    .toPlainString();
            return Optional.of(new CanonicalDistinctKey(PropertyDataType.NUMBER, canonicalNum, sha256("N:" + canonicalNum)));
        }
        if (rawValue instanceof String s) {
            String bounded = s.length() > 512 ? s.substring(0, 512) : s;
            return Optional.of(new CanonicalDistinctKey(PropertyDataType.STRING, bounded, sha256("S:" + s)));
        }
        return Optional.empty();
    }

    private static String sha256(String taggedValue) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(taggedValue.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record CanonicalDistinctKey(
            PropertyDataType valueType,
            String rawDisplayValue,
            String hashHex
    ) {
    }
}
