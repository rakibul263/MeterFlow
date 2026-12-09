package com.meterflow.metering.domain;

import com.meterflow.metering.api.FilterOperator;
import com.meterflow.metering.api.PropertyDataType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Configurable event property predicate associated with a {@link MetricDefinition}.
 */
@Entity
@Table(name = "metric_filters")
public class MetricFilter {

    private static final String VALUE_WRAPPER_KEY = "value";

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "metric_definition_id", nullable = false, updatable = false)
    private UUID metricDefinitionId;

    @Column(name = "property_name", nullable = false, length = 100)
    private String propertyName;

    @Enumerated(EnumType.STRING)
    @Column(name = "property_type", nullable = false, length = 20)
    private PropertyDataType propertyType;

    @Enumerated(EnumType.STRING)
    @Column(name = "operator", nullable = false, length = 30)
    private FilterOperator operator;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filter_value", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> filterValue;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MetricFilter() {
    }

    public MetricFilter(
            UUID id,
            UUID metricDefinitionId,
            String propertyName,
            PropertyDataType propertyType,
            FilterOperator operator,
            Object normalizedValue,
            Instant now
    ) {
        this.id = id;
        this.metricDefinitionId = metricDefinitionId;
        this.propertyName = propertyName;
        this.propertyType = propertyType;
        this.operator = operator;
        this.filterValue = Map.of(VALUE_WRAPPER_KEY, normalizedValue);
        this.createdAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMetricDefinitionId() {
        return metricDefinitionId;
    }

    public String getPropertyName() {
        return propertyName;
    }

    public PropertyDataType getPropertyType() {
        return propertyType;
    }

    public FilterOperator getOperator() {
        return operator;
    }

    public Object unwrappedValue() {
        return filterValue != null ? filterValue.get(VALUE_WRAPPER_KEY) : null;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

