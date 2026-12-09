package com.meterflow.metering.domain;

import com.meterflow.metering.api.AggregationRunStatus;
import com.meterflow.metering.api.AggregationRunType;
import com.meterflow.metering.api.ReconciliationMismatchDto;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Execution audit record for catch-up, recomputation, and reconciliation runs.
 */
@Entity
@Table(name = "aggregation_runs")
public class AggregationRun {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "run_type", nullable = false, updatable = false, length = 30)
    private AggregationRunType runType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private AggregationRunStatus status;

    @Column(name = "target_customer_id", updatable = false)
    private UUID targetCustomerId;

    @Column(name = "target_metric_id", updatable = false)
    private UUID targetMetricId;

    @Enumerated(EnumType.STRING)
    @Column(name = "granularity", updatable = false, length = 20)
    private WindowGranularity granularity;

    @Column(name = "window_start", updatable = false)
    private Instant windowStart;

    @Column(name = "window_end", updatable = false)
    private Instant windowEnd;

    @Column(name = "events_processed", nullable = false)
    private long eventsProcessed;

    @Column(name = "events_skipped", nullable = false)
    private long eventsSkipped;

    @Column(name = "events_corrected", nullable = false)
    private long eventsCorrected;

    @Column(name = "mismatch_count", nullable = false)
    private long mismatchCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "mismatch_details", nullable = false, columnDefinition = "jsonb")
    private List<ReconciliationMismatchDto> mismatchDetails;

    @Column(name = "checkpoint_event_ts")
    private Instant checkpointEventTs;

    @Column(name = "checkpoint_event_id")
    private UUID checkpointEventId;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected AggregationRun() {
    }

    public AggregationRun(
            UUID id,
            UUID organizationId,
            AggregationRunType runType,
            UUID targetCustomerId,
            UUID targetMetricId,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd,
            Instant startedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.runType = runType;
        this.status = AggregationRunStatus.RUNNING;
        this.targetCustomerId = targetCustomerId;
        this.targetMetricId = targetMetricId;
        this.granularity = granularity;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.mismatchDetails = List.of();
        this.startedAt = startedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public AggregationRunType getRunType() {
        return runType;
    }

    public AggregationRunStatus getStatus() {
        return status;
    }

    public UUID getTargetCustomerId() {
        return targetCustomerId;
    }

    public UUID getTargetMetricId() {
        return targetMetricId;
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

    public long getEventsProcessed() {
        return eventsProcessed;
    }

    public long getEventsSkipped() {
        return eventsSkipped;
    }

    public long getEventsCorrected() {
        return eventsCorrected;
    }

    public long getMismatchCount() {
        return mismatchCount;
    }

    public List<ReconciliationMismatchDto> getMismatchDetails() {
        return mismatchDetails;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void markCompleted(
            long eventsProcessed,
            long eventsSkipped,
            long eventsCorrected,
            List<ReconciliationMismatchDto> mismatches,
            Instant completedAt
    ) {
        this.eventsProcessed = eventsProcessed;
        this.eventsSkipped = eventsSkipped;
        this.eventsCorrected = eventsCorrected;
        this.mismatchDetails = mismatches == null ? List.of() : List.copyOf(mismatches);
        this.mismatchCount = this.mismatchDetails.size();
        this.status = this.mismatchCount > 0
                ? AggregationRunStatus.COMPLETED_WITH_MISMATCHES
                : AggregationRunStatus.COMPLETED;
        this.completedAt = completedAt;
    }

    public void markFailed(String reason, Instant completedAt) {
        this.status = AggregationRunStatus.FAILED;
        this.failureReason = reason != null && reason.length() > 1000 ? reason.substring(0, 1000) : reason;
        this.completedAt = completedAt;
    }
}
