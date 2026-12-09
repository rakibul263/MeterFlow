package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.RefundRecordStatus;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refund_records")
public class RefundRecordEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "credit_note_id", nullable = false, updatable = false)
    private UUID creditNoteId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "refund_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal refundAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RefundRecordStatus status;

    @Column(name = "ledger_entry_id", updatable = false)
    private UUID ledgerEntryId;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RefundRecordEntity() {
    }

    public RefundRecordEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID invoiceId,
            UUID creditNoteId,
            CurrencyCode currency,
            BigDecimal refundAmount,
            UUID ledgerEntryId,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            String idempotencyKey,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.invoiceId = invoiceId;
        this.creditNoteId = creditNoteId;
        this.currency = currency;
        this.refundAmount = refundAmount;
        this.status = RefundRecordStatus.RECORDED;
        this.ledgerEntryId = ledgerEntryId;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getCreditNoteId() { return creditNoteId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getRefundAmount() { return refundAmount; }
    public RefundRecordStatus getStatus() { return status; }
    public UUID getLedgerEntryId() { return ledgerEntryId; }
    public String getReason() { return reason; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
}
