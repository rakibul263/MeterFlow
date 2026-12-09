package com.meterflow.payments.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "dunning_history")
public class DunningHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "dunning_record_id", nullable = false, updatable = false)
    private UUID dunningRecordId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 50)
    private String eventType;

    @Column(name = "from_state", updatable = false, length = 25)
    private String fromState;

    @Column(name = "to_state", nullable = false, updatable = false, length = 25)
    private String toState;

    @Column(name = "retry_day_offset", updatable = false)
    private Integer retryDayOffset;

    @Column(name = "payment_id", updatable = false)
    private UUID paymentId;

    @Column(name = "attempt_id", updatable = false)
    private UUID attemptId;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DunningHistoryEntity() {
    }

    public DunningHistoryEntity(
            UUID id,
            UUID organizationId,
            UUID dunningRecordId,
            String eventType,
            String fromState,
            String toState,
            Integer retryDayOffset,
            UUID paymentId,
            UUID attemptId,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.dunningRecordId = dunningRecordId;
        this.eventType = eventType;
        this.fromState = fromState;
        this.toState = toState;
        this.retryDayOffset = retryDayOffset;
        this.paymentId = paymentId;
        this.attemptId = attemptId;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.reason = reason;
        this.metadata = metadata != null ? metadata : Map.of();
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getDunningRecordId() { return dunningRecordId; }
    public String getEventType() { return eventType; }
    public String getFromState() { return fromState; }
    public String getToState() { return toState; }
    public Integer getRetryDayOffset() { return retryDayOffset; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getReason() { return reason; }
    public Map<String, Object> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}
