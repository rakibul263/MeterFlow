package com.meterflow.metering.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Request body for creating a configurable billable metric within the authorized organization.
 */
public record CreateMetricRequest(
        @NotBlank(message = "Metric code is required")
        @Size(min = 2, max = 100, message = "Metric code must be between 2 and 100 characters")
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_.-]*$", message = "Metric code must start with a letter and contain letters, digits, _, ., or -")
        String code,

        @Size(min = 2, max = 100, message = "Source metric code must be between 2 and 100 characters")
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_.-]*$", message = "Source metric code format is invalid")
        String sourceMetricCode,

        @NotBlank(message = "Metric name is required")
        @Size(max = 150, message = "Metric name must not exceed 150 characters")
        String name,

        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description,

        @NotBlank(message = "Unit is required")
        @Size(max = 50, message = "Unit must not exceed 50 characters")
        String unit,

        @NotNull(message = "Aggregation type is required")
        AggregationType aggregationType,

        @Size(max = 64, message = "Event property must not exceed 64 characters")
        String eventProperty,

        PropertyDataType eventPropertyType,

        @Size(max = 20, message = "A metric may define at most 20 filters")
        @Valid
        List<MetricFilterDto> filters,

        @Size(max = 20, message = "Metadata may contain at most 20 entries")
        Map<String, Object> metadata
) {
}

