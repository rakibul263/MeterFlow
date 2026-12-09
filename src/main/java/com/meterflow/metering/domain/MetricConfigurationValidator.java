package com.meterflow.metering.domain;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.FilterOperator;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.PropertyDataType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Enforces semantic consistency between billable metric aggregation types, target event properties,
 * filter property types, and permitted comparison operators.
 */
public final class MetricConfigurationValidator {

    private static final int MAX_KEY_LENGTH = 64;
    private static final int MAX_FILTER_STRING_LENGTH = 256;
    private static final int MAX_IN_LIST_SIZE = 50;

    private MetricConfigurationValidator() {
    }

    public static void validateMetricConfiguration(
            AggregationType aggregationType,
            String eventProperty,
            PropertyDataType eventPropertyType,
            List<MetricFilterDto> filters
    ) {
        if (aggregationType == null) {
            throw new MeteringException(MeteringErrorCode.INVALID_METRIC_CONFIGURATION, "Aggregation type is required.");
        }
        String normalizedProp = (eventProperty != null && !eventProperty.isBlank())
                ? PropertyValidator.validatePropertyName(eventProperty, MAX_KEY_LENGTH)
                : null;

        switch (aggregationType) {
            case UNIQUE_COUNT -> {
                if (normalizedProp == null) {
                    throw new MeteringException(
                            MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                            "UNIQUE_COUNT aggregation requires a non-blank eventProperty."
                    );
                }
            }
            case SUM, MAXIMUM -> {
                if (normalizedProp == null && eventPropertyType != null && eventPropertyType != PropertyDataType.NUMBER) {
                    throw new MeteringException(
                            MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                            aggregationType + " only supports numeric values."
                    );
                }
                if (normalizedProp != null && eventPropertyType != null && eventPropertyType != PropertyDataType.NUMBER) {
                    throw new MeteringException(
                            MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                            aggregationType + " requires eventPropertyType NUMBER when targeting an event property."
                    );
                }
            }
            case LATEST_VALUE -> {
                if (eventPropertyType != null && eventPropertyType != PropertyDataType.NUMBER) {
                    throw new MeteringException(
                            MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                            "LATEST_VALUE numeric billing requires eventPropertyType NUMBER when specified."
                    );
                }
            }
            case COUNT -> {
                if (normalizedProp != null && eventPropertyType == PropertyDataType.NUMBER) {
                    // Valid optional presence property
                }
            }
        }

        if (filters != null) {
            for (MetricFilterDto filter : filters) {
                validateAndNormalizeFilterValue(filter);
            }
        }
    }

    public static Object validateAndNormalizeFilterValue(MetricFilterDto filter) {
        if (filter == null) {
            throw new MeteringException(MeteringErrorCode.INVALID_METRIC_CONFIGURATION, "Filter entry must not be null.");
        }
        PropertyValidator.validatePropertyName(filter.propertyName(), MAX_KEY_LENGTH);
        PropertyDataType type = filter.propertyType();
        FilterOperator operator = filter.operator();
        Object rawValue = filter.value();

        if (type == null || operator == null || rawValue == null) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Filter propertyType, operator, and value are required."
            );
        }

        return switch (type) {
            case STRING -> validateStringFilter(operator, rawValue);
            case NUMBER -> validateNumberFilter(operator, rawValue);
            case BOOLEAN -> validateBooleanFilter(operator, rawValue);
        };
    }

    private static Object validateStringFilter(FilterOperator op, Object rawValue) {
        return switch (op) {
            case EQUALS, NOT_EQUALS -> requireNonBlankString(rawValue);
            case IN -> {
                Collection<?> items = requireNonEmptyList(rawValue);
                List<String> normalized = new ArrayList<>(items.size());
                for (Object item : items) {
                    normalized.add(requireNonBlankString(item));
                }
                yield normalized;
            }
            case GREATER_THAN, GREATER_THAN_OR_EQUAL, LESS_THAN, LESS_THAN_OR_EQUAL -> throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Range operator " + op + " is invalid for STRING property filters."
            );
        };
    }

    private static Object validateNumberFilter(FilterOperator op, Object rawValue) {
        return switch (op) {
            case EQUALS, NOT_EQUALS, GREATER_THAN, GREATER_THAN_OR_EQUAL, LESS_THAN, LESS_THAN_OR_EQUAL ->
                    requireFiniteNumber(rawValue);
            case IN -> {
                Collection<?> items = requireNonEmptyList(rawValue);
                List<BigDecimal> normalized = new ArrayList<>(items.size());
                for (Object item : items) {
                    normalized.add(requireFiniteNumber(item));
                }
                yield normalized;
            }
        };
    }

    private static Object validateBooleanFilter(FilterOperator op, Object rawValue) {
        if (op != FilterOperator.EQUALS && op != FilterOperator.NOT_EQUALS) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "Operator " + op + " is invalid for BOOLEAN property filters."
            );
        }
        if (rawValue instanceof Boolean b) {
            return b;
        }
        throw new MeteringException(
                MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                "BOOLEAN property filter requires a boolean value."
        );
    }

    private static String requireNonBlankString(Object val) {
        if (!(val instanceof String str) || str.isBlank()) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "STRING property filter requires non-blank string value(s)."
            );
        }
        if (str.length() > MAX_FILTER_STRING_LENGTH) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "STRING filter value exceeds max length of " + MAX_FILTER_STRING_LENGTH + "."
            );
        }
        return str;
    }

    private static BigDecimal requireFiniteNumber(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
        }
        if (val instanceof Integer || val instanceof Long || val instanceof Short || val instanceof Byte) {
            return BigDecimal.valueOf(((Number) val).longValue());
        }
        if (val instanceof Double || val instanceof Float) {
            double d = ((Number) val).doubleValue();
            if (!Double.isFinite(d)) {
                throw new MeteringException(
                        MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                        "NUMBER filter value must be finite."
                );
            }
            BigDecimal bd = BigDecimal.valueOf(d);
            return bd.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
        }
        throw new MeteringException(
                MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                "NUMBER property filter requires finite numeric value(s)."
        );
    }

    private static Collection<?> requireNonEmptyList(Object val) {
        if (!(val instanceof Collection<?> col) || col.isEmpty() || col.size() > MAX_IN_LIST_SIZE) {
            throw new MeteringException(
                    MeteringErrorCode.INVALID_METRIC_CONFIGURATION,
                    "IN filter requires a non-empty array with at most " + MAX_IN_LIST_SIZE + " values."
            );
        }
        return col;
    }
}

