package com.meterflow.metering.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes and validates metric and source-metric codes within an organization scope.
 */
public final class MetricCodeNormalizer {

    private static final Pattern VALID_CODE = Pattern.compile("^[A-Za-z][A-Za-z0-9_.-]{1,99}$");

    private MetricCodeNormalizer() {
    }

    public static String normalize(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Metric code must not be blank."
            );
        }
        String trimmed = rawCode.trim();
        if (!VALID_CODE.matcher(trimmed).matches()) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Metric code must start with a letter and be 2-100 characters of [A-Za-z0-9_.-]."
            );
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }
}

