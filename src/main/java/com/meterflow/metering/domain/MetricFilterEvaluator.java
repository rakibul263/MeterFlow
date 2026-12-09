package com.meterflow.metering.domain;

import com.meterflow.metering.api.FilterCombinator;
import com.meterflow.metering.api.FilterOperator;
import com.meterflow.metering.api.PropertyDataType;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Type-aware, injection-free predicate evaluator for {@link MetricFilter} definitions.
 * Multiple predicates default to logical {@code AND} per Phase 0 specification, with explicit {@code OR} support.
 * Events with missing or null target properties evaluate to {@code false}.
 */
public final class MetricFilterEvaluator {

    private MetricFilterEvaluator() {
    }

    public static boolean matches(List<MetricFilter> filters, Map<String, Object> eventProperties) {
        return matches(filters, eventProperties, FilterCombinator.AND);
    }

    public static boolean matches(
            List<MetricFilter> filters,
            Map<String, Object> eventProperties,
            FilterCombinator combinator
    ) {
        if (filters == null || filters.isEmpty()) {
            return true;
        }
        FilterCombinator effective = combinator != null ? combinator : FilterCombinator.AND;
        if (effective == FilterCombinator.AND) {
            for (MetricFilter filter : filters) {
                if (!matchesSingle(filter, eventProperties)) {
                    return false;
                }
            }
            return true;
        }
        for (MetricFilter filter : filters) {
            if (matchesSingle(filter, eventProperties)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matchesSingle(MetricFilter filter, Map<String, Object> eventProperties) {
        if (filter == null) {
            throw new MeteringException(MeteringErrorCode.INVALID_METRIC_CONFIGURATION, "Filter must not be null.");
        }
        if (eventProperties == null || eventProperties.isEmpty()) {
            return false;
        }
        Object rawActual = eventProperties.get(filter.getPropertyName());
        if (rawActual == null) {
            return false;
        }

        Object expected = filter.unwrappedValue();
        if (expected == null) {
            return false;
        }

        return switch (filter.getPropertyType()) {
            case STRING -> evaluateString(filter.getOperator(), rawActual, expected);
            case NUMBER -> evaluateNumber(filter.getOperator(), rawActual, expected);
            case BOOLEAN -> evaluateBoolean(filter.getOperator(), rawActual, expected);
        };
    }

    private static boolean evaluateString(FilterOperator op, Object rawActual, Object expected) {
        if (!(rawActual instanceof String actual)) {
            return false;
        }
        return switch (op) {
            case EQUALS -> expected instanceof String exp && actual.equals(exp);
            case NOT_EQUALS -> expected instanceof String exp && !actual.equals(exp);
            case IN -> expected instanceof Collection<?> col && col.stream()
                    .anyMatch(item -> item instanceof String s && actual.equals(s));
            case GREATER_THAN, GREATER_THAN_OR_EQUAL, LESS_THAN, LESS_THAN_OR_EQUAL -> throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Unsupported operator " + op + " for STRING filter."
            );
        };
    }

    private static boolean evaluateNumber(FilterOperator op, Object rawActual, Object expected) {
        BigDecimal actual = toBigDecimalOrNull(rawActual);
        if (actual == null) {
            return false;
        }
        if (op == FilterOperator.IN) {
            if (!(expected instanceof Collection<?> col)) {
                return false;
            }
            for (Object item : col) {
                BigDecimal expNum = toBigDecimalOrNull(item);
                if (expNum != null && actual.compareTo(expNum) == 0) {
                    return true;
                }
            }
            return false;
        }
        BigDecimal exp = toBigDecimalOrNull(expected);
        if (exp == null) {
            return false;
        }
        int cmp = actual.compareTo(exp);
        return switch (op) {
            case EQUALS -> cmp == 0;
            case NOT_EQUALS -> cmp != 0;
            case GREATER_THAN -> cmp > 0;
            case GREATER_THAN_OR_EQUAL -> cmp >= 0;
            case LESS_THAN -> cmp < 0;
            case LESS_THAN_OR_EQUAL -> cmp <= 0;
            case IN -> false;
        };
    }

    private static boolean evaluateBoolean(FilterOperator op, Object rawActual, Object expected) {
        if (!(rawActual instanceof Boolean actual) || !(expected instanceof Boolean exp)) {
            return false;
        }
        return switch (op) {
            case EQUALS -> actual.booleanValue() == exp.booleanValue();
            case NOT_EQUALS -> actual.booleanValue() != exp.booleanValue();
            case IN, GREATER_THAN, GREATER_THAN_OR_EQUAL, LESS_THAN, LESS_THAN_OR_EQUAL -> throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Unsupported operator " + op + " for BOOLEAN filter."
            );
        };
    }

    public static BigDecimal toBigDecimalOrNull(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof BigDecimal bd) {
            return bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
        }
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return BigDecimal.valueOf(((Number) raw).longValue());
        }
        if (raw instanceof Double || raw instanceof Float) {
            double d = ((Number) raw).doubleValue();
            if (!Double.isFinite(d)) {
                return null;
            }
            BigDecimal bd = BigDecimal.valueOf(d);
            return bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
        }
        return null;
    }

    public static PropertyDataType detectValueType(Object raw) {
        if (raw instanceof Boolean) {
            return PropertyDataType.BOOLEAN;
        }
        if (toBigDecimalOrNull(raw) != null) {
            return PropertyDataType.NUMBER;
        }
        if (raw instanceof String) {
            return PropertyDataType.STRING;
        }
        return null;
    }
}
