package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.subscription.api.SubscriptionHistoryEventType;
import com.meterflow.subscription.api.SubscriptionStatus;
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
 * Append-only immutable audit log entry in {@code subscription_history}.
 */
@Entity
@Table(name = "subscription_history")
public class SubscriptionHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 50, updatable = false)
    private SubscriptionHistoryEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20, updatable = false)
    private SubscriptionStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20, updatable = false)
    private SubscriptionStatus toStatus;

    @Column(name = "from_plan_version_id", updatable = false)
    private UUID fromPlanVersionId;

    @Column(name = "to_plan_version_id", updatable = false)
    private UUID toPlanVersionId;

    @Column(name = "effective_at", nullable = false, updatable = false)
    private Instant effectiveAt;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, length = 120, updatable = false)
    private String actorIdentity;

    @Column(name = "reason", length = 500, updatable = false)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SubscriptionHistoryEntity() {
    }

    public SubscriptionHistoryEntity(
            UUID id,
            UUID organizationId,
            UUID subscriptionId,
            SubscriptionHistoryEventType eventType,
            SubscriptionStatus fromStatus,
            SubscriptionStatus toStatus,
            UUID fromPlanVersionId,
            UUID toPlanVersionId,
            Instant effectiveAt,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.subscriptionId = subscriptionId;
        this.eventType = eventType;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.fromPlanVersionId = fromPlanVersionId;
        this.toPlanVersionId = toPlanVersionId;
        this.effectiveAt = effectiveAt;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.reason = reason;
        this.metadata = metadata == null ? Map.of() : metadata;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public SubscriptionHistoryEventType getEventType() { return eventType; }
    public SubscriptionStatus getFromStatus() { return fromStatus; }
    public SubscriptionStatus getToStatus() { return toStatus; }
    public UUID getFromPlanVersionId() { return fromPlanVersionId; }
    public UUID getToPlanVersionId() { return toPlanVersionId; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getReason() { return reason; }
    public Map<String, Object> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}
