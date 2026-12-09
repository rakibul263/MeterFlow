package com.meterflow.metering.domain;

import com.meterflow.metering.api.AggregationRevisionReason;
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
 * Immutable revision audit entry for {@link UsageAggregation} value changes.
 */
@Entity
@Table(name = "aggregation_revisions")
public class AggregationRevision {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "aggregation_id", nullable = false, updatable = false)
    private UUID aggregationId;

    @Column(name = "revision_number", nullable = false, updatable = false)
    private long revisionNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, updatable = false, length = 40)
    private AggregationRevisionReason reason;

    @Column(name = "previous_value", updatable = false, precision = 24, scale = 6)
    private BigDecimal previousValue;

    @Column(name = "new_value", updatable = false, precision = 24, scale = 6)
    private BigDecimal newValue;

    @Column(name = "previous_event_count", updatable = false)
    private Long previousEventCount;

    @Column(name = "new_event_count", nullable = false, updatable = false)
    private long newEventCount;

    @Column(name = "trigger_event_id", updatable = false)
    private UUID triggerEventId;

    @Column(name = "run_id", updatable = false)
    private UUID runId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AggregationRevision() {
    }

    public AggregationRevision(
            UUID id,
            UUID aggregationId,
            long revisionNumber,
            AggregationRevisionReason reason,
            BigDecimal previousValue,
            BigDecimal newValue,
            Long previousEventCount,
            long newEventCount,
            UUID triggerEventId,
            UUID runId,
            Instant createdAt
    ) {
        this.id = id;
        this.aggregationId = aggregationId;
        this.revisionNumber = revisionNumber;
        this.reason = reason;
        this.previousValue = previousValue;
        this.newValue = newValue;
        this.previousEventCount = previousEventCount;
        this.newEventCount = newEventCount;
        this.triggerEventId = triggerEventId;
        this.runId = runId;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAggregationId() {
        return aggregationId;
    }

    public long getRevisionNumber() {
        return revisionNumber;
    }

    public AggregationRevisionReason getReason() {
        return reason;
    }

    public BigDecimal getPreviousValue() {
        return previousValue;
    }

    public BigDecimal getNewValue() {
        return newValue;
    }

    public Long getPreviousEventCount() {
        return previousEventCount;
    }

    public long getNewEventCount() {
        return newEventCount;
    }

    public UUID getTriggerEventId() {
        return triggerEventId;
    }

    public UUID getRunId() {
        return runId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
