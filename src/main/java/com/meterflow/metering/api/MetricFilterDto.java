package com.meterflow.metering.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Structured event filter rule attached to a billable metric definition.
 */
public record MetricFilterDto(
        @NotBlank(message = "Property name is required")
        @Size(max = 64, message = "Property name must not exceed 64 characters")
        @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]*$", message = "Property name must be alphanumeric with underscores")
        String propertyName,

        @NotNull(message = "Property data type is required")
        PropertyDataType propertyType,

        @NotNull(message = "Filter operator is required")
        FilterOperator operator,

        @NotNull(message = "Filter value is required")
        Object value
) {
}

