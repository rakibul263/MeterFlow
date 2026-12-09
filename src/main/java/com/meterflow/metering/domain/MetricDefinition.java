package com.meterflow.metering.domain;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.PropertyDataType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Organization-owned billable metric definition persisted in {@code metric_definitions}.
 */
@Entity
@Table(name = "metric_definitions")
public class MetricDefinition {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "code", nullable = false, length = 100)
    private String code;

    @Column(name = "source_metric_code", nullable = false, length = 100)
    private String sourceMetricCode;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "unit", nullable = false, length = 50)
    private String unit;

    @Enumerated(EnumType.STRING)
    @Column(name = "aggregation_type", nullable = false, length = 20)
    private AggregationType aggregationType;

    @Column(name = "event_property", length = 100)
    private String eventProperty;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_property_type", length = 20)
    private PropertyDataType eventPropertyType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MetricStatus status;

    @Column(name = "active", nullable = false)
    private boolean active;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MetricDefinition() {
    }

    public MetricDefinition(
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
            Map<String, Object> metadata,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.code = code;
        this.sourceMetricCode = sourceMetricCode;
        this.name = name;
        this.description = description;
        this.unit = unit;
        this.aggregationType = aggregationType;
        this.eventProperty = eventProperty;
        this.eventPropertyType = eventPropertyType;
        this.status = MetricStatus.ACTIVE;
        this.active = true;
        this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getCode() {
        return code;
    }

    public String getSourceMetricCode() {
        return sourceMetricCode;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getUnit() {
        return unit;
    }

    public AggregationType getAggregationType() {
        return aggregationType;
    }

    public String getEventProperty() {
        return eventProperty;
    }

    public PropertyDataType getEventPropertyType() {
        return eventPropertyType;
    }

    public MetricStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return active && status == MetricStatus.ACTIVE;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void update(
            String name,
            String description,
            String unit,
            AggregationType aggregationType,
            String eventProperty,
            PropertyDataType eventPropertyType,
            Map<String, Object> metadata,
            Instant now
    ) {
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (description != null) {
            this.description = description.isBlank() ? null : description.trim();
        }
        if (unit != null && !unit.isBlank()) {
            this.unit = unit.trim();
        }
        if (aggregationType != null) {
            this.aggregationType = aggregationType;
        }
        this.eventProperty = eventProperty;
        this.eventPropertyType = eventPropertyType;
        if (metadata != null) {
            this.metadata = Map.copyOf(metadata);
        }
        this.updatedAt = now;
    }

    public void archive(Instant now) {
        this.status = MetricStatus.ARCHIVED;
        this.active = false;
        this.updatedAt = now;
    }
}

