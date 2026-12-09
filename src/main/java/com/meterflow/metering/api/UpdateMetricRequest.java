package com.meterflow.metering.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Request body for updating mutable billable metric attributes, properties, and filters.
 */
public record UpdateMetricRequest(
        @Size(min = 1, max = 150, message = "Metric name must be between 1 and 150 characters")
        String name,

        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description,

        @Size(min = 1, max = 50, message = "Unit must be between 1 and 50 characters")
        String unit,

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

