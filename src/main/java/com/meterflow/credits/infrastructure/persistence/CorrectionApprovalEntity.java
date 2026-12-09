package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CorrectionApprovalDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "correction_approvals")
public class CorrectionApprovalEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "correction_request_id", nullable = false, updatable = false)
    private UUID correctionRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, updatable = false, length = 20)
    private CorrectionApprovalDecision decision;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "comment", updatable = false, length = 500)
    private String comment;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CorrectionApprovalEntity() {
    }

    public CorrectionApprovalEntity(
            UUID id,
            UUID organizationId,
            UUID correctionRequestId,
            CorrectionApprovalDecision decision,
            UUID actorUserId,
            String actorIdentity,
            String comment,
            Instant decidedAt,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.correctionRequestId = correctionRequestId;
        this.decision = decision;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.comment = comment;
        this.decidedAt = decidedAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCorrectionRequestId() { return correctionRequestId; }
    public CorrectionApprovalDecision getDecision() { return decision; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getComment() { return comment; }
    public Instant getDecidedAt() { return decidedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
