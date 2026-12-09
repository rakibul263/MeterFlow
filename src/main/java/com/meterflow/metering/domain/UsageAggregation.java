package com.meterflow.metering.domain;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.WindowGranularity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Persisted aggregated usage rollup per organization, customer, metric, and time window.
 */
@Entity
@Table(name = "usage_aggregations")
public class UsageAggregation {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "metric_definition_id", nullable = false, updatable = false)
    private UUID metricDefinitionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "granularity", nullable = false, updatable = false, length = 20)
    private WindowGranularity granularity;

    @Column(name = "window_start", nullable = false, updatable = false)
    private Instant windowStart;

    @Column(name = "window_end", nullable = false, updatable = false)
    private Instant windowEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "aggregation_type", nullable = false, updatable = false, length = 20)
    private AggregationType aggregationType;

    @Column(name = "aggregated_value", precision = 24, scale = 6)
    private BigDecimal aggregatedValue;

    @Column(name = "latest_value_text", length = 512)
    private String latestValueText;

    @Enumerated(EnumType.STRING)
    @Column(name = "latest_value_type", length = 20)
    private PropertyDataType latestValueType;

    @Column(name = "event_count", nullable = false)
    private long eventCount;

    @Column(name = "first_event_timestamp")
    private Instant firstEventTimestamp;

    @Column(name = "last_event_timestamp")
    private Instant lastEventTimestamp;

    @Column(name = "latest_event_timestamp")
    private Instant latestEventTimestamp;

    @Column(name = "latest_event_id")
    private UUID latestEventId;

    @Column(name = "result_revision", nullable = false)
    private long resultRevision;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "applied_filters_snapshot", nullable = false, columnDefinition = "jsonb")
    private List<MetricFilterDto> appliedFiltersSnapshot;

    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UsageAggregation() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getMetricDefinitionId() {
        return metricDefinitionId;
    }

    public WindowGranularity getGranularity() {
        return granularity;
    }

    public Instant getWindowStart() {
        return windowStart;
    }

    public Instant getWindowEnd() {
        return windowEnd;
    }

    public AggregationType getAggregationType() {
        return aggregationType;
    }

    public BigDecimal getAggregatedValue() {
        return aggregatedValue;
    }

    public String getLatestValueText() {
        return latestValueText;
    }

    public PropertyDataType getLatestValueType() {
        return latestValueType;
    }

    public long getEventCount() {
        return eventCount;
    }

    public Instant getFirstEventTimestamp() {
        return firstEventTimestamp;
    }

    public Instant getLastEventTimestamp() {
        return lastEventTimestamp;
    }

    public Instant getLatestEventTimestamp() {
        return latestEventTimestamp;
    }

    public UUID getLatestEventId() {
        return latestEventId;
    }

    public long getResultRevision() {
        return resultRevision;
    }

    public long getSourceVersion() {
        return sourceVersion;
    }

    public List<MetricFilterDto> getAppliedFiltersSnapshot() {
        return appliedFiltersSnapshot;
    }

    public Instant getCalculatedAt() {
        return calculatedAt;
    }
}
