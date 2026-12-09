package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "credit_notes")
public class CreditNoteEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "credit_note_number", length = 64)
    private String creditNoteNumber;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "correction_request_id", updatable = false)
    private UUID correctionRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "settlement_type", nullable = false, length = 35)
    private CreditNoteSettlementType settlementType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private CreditNoteStatus status;

    @Column(name = "subtotal_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal subtotalAmount;

    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxAmount;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "created_by_user_id", updatable = false)
    private UUID createdByUserId;

    @Column(name = "created_by_identity", nullable = false, updatable = false, length = 120)
    private String createdByIdentity;

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_by_identity", length = 120)
    private String approvedByIdentity;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Column(name = "credit_grant_id")
    private UUID creditGrantId;

    @Column(name = "ledger_entry_id")
    private UUID ledgerEntryId;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CreditNoteEntity() {
    }

    public CreditNoteEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID invoiceId,
            UUID correctionRequestId,
            CurrencyCode currency,
            CreditNoteSettlementType settlementType,
            CreditNoteStatus status,
            BigDecimal subtotalAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String reason,
            UUID createdByUserId,
            String createdByIdentity,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.invoiceId = invoiceId;
        this.correctionRequestId = correctionRequestId;
        this.currency = currency;
        this.settlementType = settlementType;
        this.status = status;
        this.subtotalAmount = subtotalAmount;
        this.taxAmount = taxAmount;
        this.totalAmount = totalAmount;
        this.reason = reason;
        this.createdByUserId = createdByUserId;
        this.createdByIdentity = createdByIdentity;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void submitForApproval(Instant now) {
        this.status = CreditNoteStatus.PENDING_APPROVAL;
        this.updatedAt = now;
    }

    public void approve(UUID actorUserId, String actorIdentity, Instant now) {
        this.status = CreditNoteStatus.APPROVED;
        this.approvedByUserId = actorUserId;
        this.approvedByIdentity = actorIdentity;
        this.approvedAt = now;
        this.updatedAt = now;
    }

    public void markFinalized(String number, UUID creditGrantId, UUID ledgerEntryId, Instant now) {
        this.creditNoteNumber = number;
        this.creditGrantId = creditGrantId;
        this.ledgerEntryId = ledgerEntryId;
        this.status = CreditNoteStatus.FINALIZED;
        this.finalizedAt = now;
        this.updatedAt = now;
    }

    public void voidNote(Instant now) {
        this.status = CreditNoteStatus.VOIDED;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getCreditNoteNumber() { return creditNoteNumber; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getCorrectionRequestId() { return correctionRequestId; }
    public CurrencyCode getCurrency() { return currency; }
    public CreditNoteSettlementType getSettlementType() { return settlementType; }
    public CreditNoteStatus getStatus() { return status; }
    public BigDecimal getSubtotalAmount() { return subtotalAmount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getReason() { return reason; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public String getCreatedByIdentity() { return createdByIdentity; }
    public UUID getApprovedByUserId() { return approvedByUserId; }
    public String getApprovedByIdentity() { return approvedByIdentity; }
    public Instant getApprovedAt() { return approvedAt; }
    public Instant getFinalizedAt() { return finalizedAt; }
    public UUID getCreditGrantId() { return creditGrantId; }
    public UUID getLedgerEntryId() { return ledgerEntryId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
