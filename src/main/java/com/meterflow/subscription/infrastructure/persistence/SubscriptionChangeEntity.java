package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.subscription.api.ChangeTiming;
import com.meterflow.subscription.api.SubscriptionChangeStatus;
import com.meterflow.subscription.api.SubscriptionChangeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * Immediate or scheduled end-of-period plan/seat change persisted in {@code subscription_changes}.
 */
@Entity
@Table(name = "subscription_changes")
public class SubscriptionChangeEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false, length = 30, updatable = false)
    private SubscriptionChangeType changeType;

    @Enumerated(EnumType.STRING)
    @Column(name = "timing", nullable = false, length = 20, updatable = false)
    private ChangeTiming timing;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SubscriptionChangeStatus status;

    @Column(name = "from_plan_id", nullable = false, updatable = false)
    private UUID fromPlanId;

    @Column(name = "from_plan_version_id", nullable = false, updatable = false)
    private UUID fromPlanVersionId;

    @Column(name = "to_plan_id", nullable = false, updatable = false)
    private UUID toPlanId;

    @Column(name = "to_plan_version_id", nullable = false, updatable = false)
    private UUID toPlanVersionId;

    @Column(name = "from_seat_count", nullable = false, updatable = false)
    private int fromSeatCount;

    @Column(name = "to_seat_count", nullable = false, updatable = false)
    private int toSeatCount;

    @Column(name = "effective_at", nullable = false, updatable = false)
    private Instant effectiveAt;

    @Column(name = "applied_at")
    private Instant appliedAt;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "requested_by", length = 120)
    private String requestedBy;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SubscriptionChangeEntity() {
    }

    public SubscriptionChangeEntity(
            UUID id,
            UUID organizationId,
            UUID subscriptionId,
            SubscriptionChangeType changeType,
            ChangeTiming timing,
            SubscriptionChangeStatus status,
            UUID fromPlanId,
            UUID fromPlanVersionId,
            UUID toPlanId,
            UUID toPlanVersionId,
            int fromSeatCount,
            int toSeatCount,
            Instant effectiveAt,
            Instant appliedAt,
            String reason,
            String requestedBy,
            String idempotencyKey,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.subscriptionId = subscriptionId;
        this.changeType = changeType;
        this.timing = timing;
        this.status = status;
        this.fromPlanId = fromPlanId;
        this.fromPlanVersionId = fromPlanVersionId;
        this.toPlanId = toPlanId;
        this.toPlanVersionId = toPlanVersionId;
        this.fromSeatCount = fromSeatCount;
        this.toSeatCount = toSeatCount;
        this.effectiveAt = effectiveAt;
        this.appliedAt = appliedAt;
        this.reason = reason;
        this.requestedBy = requestedBy;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public SubscriptionChangeType getChangeType() { return changeType; }
    public ChangeTiming getTiming() { return timing; }
    public SubscriptionChangeStatus getStatus() { return status; }
    public UUID getFromPlanId() { return fromPlanId; }
    public UUID getFromPlanVersionId() { return fromPlanVersionId; }
    public UUID getToPlanId() { return toPlanId; }
    public UUID getToPlanVersionId() { return toPlanVersionId; }
    public int getFromSeatCount() { return fromSeatCount; }
    public int getToSeatCount() { return toSeatCount; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public Instant getAppliedAt() { return appliedAt; }
    public String getReason() { return reason; }
    public String getRequestedBy() { return requestedBy; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void markApplied(Instant appliedAt) {
        this.status = SubscriptionChangeStatus.APPLIED;
        this.appliedAt = appliedAt;
        this.updatedAt = appliedAt;
    }

    public void markCancelled(Instant now) {
        this.status = SubscriptionChangeStatus.CANCELLED;
        this.updatedAt = now;
    }

    public void markSuperseded(Instant now) {
        this.status = SubscriptionChangeStatus.SUPERSEDED;
        this.updatedAt = now;
    }
}
