package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CorrectionRequestStatus;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "correction_requests")
public class CorrectionRequestEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "dispute_id", updatable = false)
    private UUID disputeId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_line_ids", nullable = false, updatable = false, columnDefinition = "jsonb")
    private List<UUID> targetLineIds;

    @Column(name = "target_line_scope", nullable = false, updatable = false, length = 160)
    private String targetLineScope;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "settlement_type", nullable = false, updatable = false, length = 35)
    private CreditNoteSettlementType settlementType;

    @Column(name = "proposed_subtotal_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal proposedSubtotalAmount;

    @Column(name = "proposed_tax_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal proposedTaxAmount;

    @Column(name = "proposed_total_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal proposedTotalAmount;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supporting_evidence", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> supportingEvidence;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private CorrectionRequestStatus status;

    @Column(name = "created_by_user_id", updatable = false)
    private UUID createdByUserId;

    @Column(name = "created_by_identity", nullable = false, updatable = false, length = 120)
    private String createdByIdentity;

    @Column(name = "reviewed_by_user_id")
    private UUID reviewedByUserId;

    @Column(name = "reviewed_by_identity", length = 120)
    private String reviewedByIdentity;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_notes", length = 500)
    private String reviewNotes;

    @Column(name = "resulting_credit_note_id")
    private UUID resultingCreditNoteId;

    @Column(name = "executed_at")
    private Instant executedAt;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CorrectionRequestEntity() {
    }

    public CorrectionRequestEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID invoiceId,
            UUID disputeId,
            List<UUID> targetLineIds,
            String targetLineScope,
            CurrencyCode currency,
            CreditNoteSettlementType settlementType,
            BigDecimal proposedSubtotalAmount,
            BigDecimal proposedTaxAmount,
            BigDecimal proposedTotalAmount,
            String reason,
            Map<String, Object> supportingEvidence,
            UUID createdByUserId,
            String createdByIdentity,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.invoiceId = invoiceId;
        this.disputeId = disputeId;
        this.targetLineIds = targetLineIds == null ? List.of() : List.copyOf(targetLineIds);
        this.targetLineScope = targetLineScope;
        this.currency = currency;
        this.settlementType = settlementType;
        this.proposedSubtotalAmount = proposedSubtotalAmount;
        this.proposedTaxAmount = proposedTaxAmount;
        this.proposedTotalAmount = proposedTotalAmount;
        this.reason = reason;
        this.supportingEvidence = supportingEvidence == null ? Map.of() : supportingEvidence;
        this.status = CorrectionRequestStatus.PENDING_REVIEW;
        this.createdByUserId = createdByUserId;
        this.createdByIdentity = createdByIdentity;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void approve(UUID actorUserId, String actorIdentity, String notes, Instant now) {
        this.status = CorrectionRequestStatus.APPROVED;
        this.reviewedByUserId = actorUserId;
        this.reviewedByIdentity = actorIdentity;
        this.reviewNotes = notes;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void reject(UUID actorUserId, String actorIdentity, String notes, Instant now) {
        this.status = CorrectionRequestStatus.REJECTED;
        this.reviewedByUserId = actorUserId;
        this.reviewedByIdentity = actorIdentity;
        this.reviewNotes = notes;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void markExecuted(UUID creditNoteId, Instant now) {
        this.status = CorrectionRequestStatus.EXECUTED;
        this.resultingCreditNoteId = creditNoteId;
        this.executedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getDisputeId() { return disputeId; }
    public List<UUID> getTargetLineIds() { return targetLineIds; }
    public String getTargetLineScope() { return targetLineScope; }
    public CurrencyCode getCurrency() { return currency; }
    public CreditNoteSettlementType getSettlementType() { return settlementType; }
    public BigDecimal getProposedSubtotalAmount() { return proposedSubtotalAmount; }
    public BigDecimal getProposedTaxAmount() { return proposedTaxAmount; }
    public BigDecimal getProposedTotalAmount() { return proposedTotalAmount; }
    public String getReason() { return reason; }
    public Map<String, Object> getSupportingEvidence() { return supportingEvidence; }
    public CorrectionRequestStatus getStatus() { return status; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public String getCreatedByIdentity() { return createdByIdentity; }
    public UUID getReviewedByUserId() { return reviewedByUserId; }
    public String getReviewedByIdentity() { return reviewedByIdentity; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewNotes() { return reviewNotes; }
    public UUID getResultingCreditNoteId() { return resultingCreditNoteId; }
    public Instant getExecutedAt() { return executedAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
