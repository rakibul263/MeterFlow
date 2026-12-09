package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.DisputeStatus;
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

@Entity
@Table(name = "dispute_history")
public class DisputeHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "dispute_id", nullable = false, updatable = false)
    private UUID disputeId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 40)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 25)
    private DisputeStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 25)
    private DisputeStatus toStatus;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "reason", updatable = false, length = 1000)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DisputeHistoryEntity() {
    }

    public DisputeHistoryEntity(
            UUID id,
            UUID organizationId,
            UUID disputeId,
            String eventType,
            DisputeStatus fromStatus,
            DisputeStatus toStatus,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.disputeId = disputeId;
        this.eventType = eventType;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.reason = reason;
        this.metadata = metadata == null ? Map.of() : metadata;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getDisputeId() { return disputeId; }
    public String getEventType() { return eventType; }
    public DisputeStatus getFromStatus() { return fromStatus; }
    public DisputeStatus getToStatus() { return toStatus; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getReason() { return reason; }
    public Map<String, Object> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}
