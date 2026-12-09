package com.meterflow.metering.domain;

import com.meterflow.metering.api.BatchIngestionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Audit summary of a single batch usage ingestion submission persisted in {@code usage_event_batches}.
 */
@Entity
@Table(name = "usage_event_batches")
public class UsageEventBatch {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(name = "received_count", nullable = false, updatable = false)
    private int receivedCount;

    @Column(name = "accepted_count", nullable = false, updatable = false)
    private int acceptedCount;

    @Column(name = "duplicate_count", nullable = false, updatable = false)
    private int duplicateCount;

    @Column(name = "conflict_count", nullable = false, updatable = false)
    private int conflictCount;

    @Column(name = "rejected_count", nullable = false, updatable = false)
    private int rejectedCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 30)
    private BatchIngestionStatus status;

    @Column(name = "correlation_id", updatable = false, length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected UsageEventBatch() {
    }

    public UsageEventBatch(
            UUID id,
            UUID organizationId,
            UUID actorUserId,
            int receivedCount,
            int acceptedCount,
            int duplicateCount,
            int conflictCount,
            int rejectedCount,
            BatchIngestionStatus status,
            String correlationId,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.actorUserId = actorUserId;
        this.receivedCount = receivedCount;
        this.acceptedCount = acceptedCount;
        this.duplicateCount = duplicateCount;
        this.conflictCount = conflictCount;
        this.rejectedCount = rejectedCount;
        this.status = status;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public BatchIngestionStatus getStatus() {
        return status;
    }
}

