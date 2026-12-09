package com.meterflow.metering.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable keyset watermark for resumable catch-up aggregation processing.
 */
@Entity
@Table(name = "aggregation_checkpoints")
public class AggregationCheckpoint {

    @Id
    @Column(name = "checkpoint_key", nullable = false, length = 120)
    private String checkpointKey;

    @Column(name = "last_event_timestamp")
    private Instant lastEventTimestamp;

    @Column(name = "last_event_id")
    private UUID lastEventId;

    @Column(name = "last_run_id")
    private UUID lastRunId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AggregationCheckpoint() {
    }

    public AggregationCheckpoint(String checkpointKey, Instant updatedAt) {
        this.checkpointKey = checkpointKey;
        this.updatedAt = updatedAt;
    }

    public String getCheckpointKey() {
        return checkpointKey;
    }

    public Instant getLastEventTimestamp() {
        return lastEventTimestamp;
    }

    public UUID getLastEventId() {
        return lastEventId;
    }

    public UUID getLastRunId() {
        return lastRunId;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void advance(Instant lastEventTimestamp, UUID lastEventId, UUID lastRunId, Instant updatedAt) {
        this.lastEventTimestamp = lastEventTimestamp;
        this.lastEventId = lastEventId;
        this.lastRunId = lastRunId;
        this.updatedAt = updatedAt;
    }
}
