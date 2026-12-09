package com.meterflow.metering.domain;

import com.meterflow.metering.api.PropertyDataType;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Extracts type-safe numeric or typed property values from usage events according to metric definitions.
 */
public final class EventValueExtractor {

    private EventValueExtractor() {
    }

    public static Optional<BigDecimal> extractNumeric(MetricDefinition metric, AggregatableUsageRecord event) {
        String prop = metric.getEventProperty();
        if (prop == null || prop.isBlank()) {
            return Optional.ofNullable(event.quantity());
        }
        if (event.properties() == null) {
            return Optional.empty();
        }
        Object raw = event.properties().get(prop);
        return Optional.ofNullable(MetricFilterEvaluator.toBigDecimalOrNull(raw));
    }

    public static Optional<ExtractedLatestValue> extractLatest(MetricDefinition metric, AggregatableUsageRecord event) {
        String prop = metric.getEventProperty();
        if (prop == null || prop.isBlank()) {
            if (event.quantity() == null) {
                return Optional.empty();
            }
            BigDecimal norm = normalize(event.quantity());
            return Optional.of(new ExtractedLatestValue(PropertyDataType.NUMBER, norm, norm.toPlainString()));
        }
        if (event.properties() == null) {
            return Optional.empty();
        }
        Object raw = event.properties().get(prop);
        if (raw == null) {
            return Optional.empty();
        }
        BigDecimal num = MetricFilterEvaluator.toBigDecimalOrNull(raw);
        if (num != null) {
            return Optional.of(new ExtractedLatestValue(PropertyDataType.NUMBER, num, num.toPlainString()));
        }
        if (raw instanceof Boolean b) {
            return Optional.of(new ExtractedLatestValue(PropertyDataType.BOOLEAN, null, b.toString()));
        }
        if (raw instanceof String s) {
            String bounded = s.length() > 512 ? s.substring(0, 512) : s;
            return Optional.of(new ExtractedLatestValue(PropertyDataType.STRING, null, bounded));
        }
        return Optional.empty();
    }

    public static boolean hasRequiredCountProperty(MetricDefinition metric, AggregatableUsageRecord event) {
        String prop = metric.getEventProperty();
        if (prop == null || prop.isBlank()) {
            return true;
        }
        return event.properties() != null && event.properties().get(prop) != null;
    }

    private static BigDecimal normalize(BigDecimal bd) {
        return bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
    }

    public record ExtractedLatestValue(
            PropertyDataType valueType,
            BigDecimal numericValue,
            String textValue
    ) {
    }
}
