package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.DisputeCategory;
import com.meterflow.credits.api.DisputeStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "disputes")
public class DisputeEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "invoice_line_id", updatable = false)
    private UUID invoiceLineId;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, updatable = false, length = 35)
    private DisputeCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private DisputeStatus status;

    @Column(name = "customer_explanation", nullable = false, updatable = false, length = 1500)
    private String customerExplanation;

    @Column(name = "internal_notes", length = 1500)
    private String internalNotes;

    @Column(name = "opened_by_user_id", updatable = false)
    private UUID openedByUserId;

    @Column(name = "opened_by_identity", nullable = false, updatable = false, length = 120)
    private String openedByIdentity;

    @Column(name = "assigned_reviewer_user_id")
    private UUID assignedReviewerUserId;

    @Column(name = "assigned_reviewer_identity", length = 120)
    private String assignedReviewerIdentity;

    @Column(name = "resolution_outcome", length = 1000)
    private String resolutionOutcome;

    @Column(name = "resolved_by_user_id")
    private UUID resolvedByUserId;

    @Column(name = "resolved_by_identity", length = 120)
    private String resolvedByIdentity;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DisputeEntity() {
    }

    public DisputeEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID invoiceId,
            UUID invoiceLineId,
            DisputeCategory category,
            String customerExplanation,
            UUID openedByUserId,
            String openedByIdentity,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.invoiceId = invoiceId;
        this.invoiceLineId = invoiceLineId;
        this.category = category;
        this.status = DisputeStatus.OPEN;
        this.customerExplanation = customerExplanation;
        this.openedByUserId = openedByUserId;
        this.openedByIdentity = openedByIdentity;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void moveToReview(UUID reviewerUserId, String reviewerIdentity, String notes, Instant now) {
        this.status = DisputeStatus.UNDER_REVIEW;
        if (reviewerUserId != null) {
            this.assignedReviewerUserId = reviewerUserId;
        }
        if (reviewerIdentity != null && !reviewerIdentity.isBlank()) {
            this.assignedReviewerIdentity = reviewerIdentity;
        }
        if (notes != null && !notes.isBlank()) {
            this.internalNotes = notes;
        }
        this.updatedAt = now;
    }

    public void requestInformation(String notes, Instant now) {
        this.status = DisputeStatus.NEEDS_INFORMATION;
        if (notes != null && !notes.isBlank()) {
            this.internalNotes = notes;
        }
        this.updatedAt = now;
    }

    public void respondWithInfo(String additionalNotes, Instant now) {
        this.status = DisputeStatus.UNDER_REVIEW;
        if (additionalNotes != null && !additionalNotes.isBlank()) {
            this.internalNotes = (this.internalNotes == null || this.internalNotes.isBlank())
                    ? additionalNotes
                    : (this.internalNotes + " | " + additionalNotes);
            if (this.internalNotes.length() > 1500) {
                this.internalNotes = this.internalNotes.substring(this.internalNotes.length() - 1500);
            }
        }
        this.updatedAt = now;
    }

    public void resolveOrReject(
            DisputeStatus targetStatus,
            String outcome,
            UUID resolverUserId,
            String resolverIdentity,
            Instant now
    ) {
        this.status = targetStatus;
        this.resolutionOutcome = outcome;
        this.resolvedByUserId = resolverUserId;
        this.resolvedByIdentity = resolverIdentity;
        this.resolvedAt = now;
        this.updatedAt = now;
    }

    public void close(Instant now) {
        this.status = DisputeStatus.CLOSED;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getInvoiceLineId() { return invoiceLineId; }
    public DisputeCategory getCategory() { return category; }
    public DisputeStatus getStatus() { return status; }
    public String getCustomerExplanation() { return customerExplanation; }
    public String getInternalNotes() { return internalNotes; }
    public UUID getOpenedByUserId() { return openedByUserId; }
    public String getOpenedByIdentity() { return openedByIdentity; }
    public UUID getAssignedReviewerUserId() { return assignedReviewerUserId; }
    public String getAssignedReviewerIdentity() { return assignedReviewerIdentity; }
    public String getResolutionOutcome() { return resolutionOutcome; }
    public UUID getResolvedByUserId() { return resolvedByUserId; }
    public String getResolvedByIdentity() { return resolvedByIdentity; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
