package com.meterflow.metering.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Public API representation of a billable metric definition and its filters.
 */
public record MetricResponse(
        UUID id,
        UUID organizationId,
        String code,
        String sourceMetricCode,
        String name,
        String description,
        String unit,
        AggregationType aggregationType,
        String eventProperty,
        PropertyDataType eventPropertyType,
        MetricStatus status,
        boolean active,
        List<MetricFilterDto> filters,
        Map<String, Object> metadata,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}

