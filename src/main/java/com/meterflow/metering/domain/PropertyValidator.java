package com.meterflow.metering.domain;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Validates usage event quantities ({@code NUMERIC(24,6)}) and flat event properties
 * without SQL injection exposure, floating-point drift, or silent rounding.
 */
public final class PropertyValidator {

    public static final Pattern VALID_PROPERTY_NAME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]{0,63}$");
    private static final int MAX_QUANTITY_INTEGER_DIGITS = 18;
    private static final int MAX_QUANTITY_SCALE = 6;

    private PropertyValidator() {
    }

    public static String validatePropertyName(String rawName, int maxLength) {
        if (rawName == null || rawName.isBlank()) {
            throw new MeteringException(MeteringErrorCode.INVALID_EVENT_PROPERTY, "Property name must not be blank.");
        }
        String trimmed = rawName.trim();
        if (trimmed.length() > maxLength || !VALID_PROPERTY_NAME.matcher(trimmed).matches()) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_EVENT_PROPERTY,
                    "Invalid property name '" + trimmed + "'. Use alphanumeric characters and underscores starting with a letter."
            );
        }
        return trimmed;
    }

    public static BigDecimal validateQuantity(BigDecimal rawQuantity) {
        if (rawQuantity == null) {
            throw new MeteringException(MeteringErrorCode.QUANTITY_INVALID, "Quantity is required.");
        }
        if (rawQuantity.signum() < 0) {
            throw new MeteringException(MeteringErrorCode.QUANTITY_INVALID, "Quantity must be >= 0.");
        }
        BigDecimal normalized = rawQuantity.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : rawQuantity.stripTrailingZeros();
        int scale = Math.max(0, normalized.scale());
        if (scale > MAX_QUANTITY_SCALE) {
            throw new MeteringException(
                    MeteringErrorCode.QUANTITY_INVALID,
                    "Quantity supports at most 6 fractional decimal places without rounding."
            );
        }
        int integerDigits = normalized.precision() - normalized.scale();
        if (integerDigits > MAX_QUANTITY_INTEGER_DIGITS) {
            throw new MeteringException(
                    MeteringErrorCode.QUANTITY_INVALID,
                    "Quantity exceeds maximum supported precision (NUMERIC(24,6))."
            );
        }
        return normalized;
    }

    public static Map<String, Object> validateAndCanonicalizeProperties(
            Map<String, Object> rawProperties,
            int maxEntries,
            int maxKeyLength,
            int maxValueLength
    ) {
        if (rawProperties == null || rawProperties.isEmpty()) {
            return Map.of();
        }
        if (rawProperties.size() > maxEntries) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_EVENT_PROPERTY,
                    "Event exceeds maximum permitted property count of " + maxEntries + "."
            );
        }
        TreeMap<String, Object> sorted = new TreeMap<>();
        for (Map.Entry<String, Object> entry : rawProperties.entrySet()) {
            String key = validatePropertyName(entry.getKey(), maxKeyLength);
            Object val = sanitizePrimitiveValue(key, entry.getValue(), maxValueLength);
            if (sorted.containsKey(key)) {
                throw new MeteringException(
                        MeteringErrorCode.INVALID_EVENT_PROPERTY,
                        "Duplicate normalized property key '" + key + "'."
                );
            }
            sorted.put(key, val);
        }
        return Collections.unmodifiableSortedMap(sorted);
    }

    public static Object sanitizePrimitiveValue(String key, Object value, int maxStringLength) {
        if (value == null) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_EVENT_PROPERTY,
                    "Property '" + key + "' value must not be null."
            );
        }
        if (value instanceof Map<?, ?> || value instanceof Collection<?> || value.getClass().isArray()) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_EVENT_PROPERTY,
                    "Property '" + key + "' cannot use nested objects or arrays."
            );
        }
        if (value instanceof String str) {
            if (str.length() > maxStringLength) {
                throw new MeteringException(
                        MeteringErrorCode.INVALID_EVENT_PROPERTY,
                        "Property '" + key + "' exceeds max length of " + maxStringLength + " characters."
                );
            }
            return str;
        }
        if (value instanceof Boolean boolVal) {
            return boolVal;
        }
        if (value instanceof BigDecimal bd) {
            return canonicalBigDecimal(bd, key);
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (!Double.isFinite(d)) {
                throw new MeteringException(
                        MeteringErrorCode.INVALID_EVENT_PROPERTY,
                        "Property '" + key + "' contains non-finite numeric value."
                );
            }
            return canonicalBigDecimal(BigDecimal.valueOf(d), key);
        }
        throw new MeteringException(
                MeteringErrorCode.INVALID_EVENT_PROPERTY,
                "Unsupported data type for property '" + key + "'."
        );
    }

    private static BigDecimal canonicalBigDecimal(BigDecimal bd, String key) {
        if (bd.scale() > 12 || bd.precision() > 34) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_EVENT_PROPERTY,
                    "Numeric property '" + key + "' exceeds supported precision."
            );
        }
        return bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
    }
}

