package com.meterflow.metering.domain;

import com.meterflow.metering.api.ContributionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Per-event idempotency and traceability link persisted in {@code aggregation_event_processing}.
 */
@Entity
@Table(name = "aggregation_event_processing")
public class AggregationEventProcessingEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "aggregation_id", nullable = false, updatable = false)
    private UUID aggregationId;

    @Column(name = "usage_event_id", nullable = false, updatable = false)
    private UUID usageEventId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "metric_definition_id", nullable = false, updatable = false)
    private UUID metricDefinitionId;

    @Column(name = "event_timestamp", nullable = false, updatable = false)
    private Instant eventTimestamp;

    @Enumerated(EnumType.STRING)
    @Column(name = "contribution_status", nullable = false, length = 30)
    private ContributionStatus contributionStatus;

    @Column(name = "contributed_value", precision = 24, scale = 6)
    private BigDecimal contributedValue;

    @Column(name = "applied_at_revision", nullable = false)
    private long appliedAtRevision;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected AggregationEventProcessingEntity() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getAggregationId() {
        return aggregationId;
    }

    public UUID getUsageEventId() {
        return usageEventId;
    }

    public Instant getEventTimestamp() {
        return eventTimestamp;
    }

    public ContributionStatus getContributionStatus() {
        return contributionStatus;
    }

    public BigDecimal getContributedValue() {
        return contributedValue;
    }

    public long getAppliedAtRevision() {
        return appliedAtRevision;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
