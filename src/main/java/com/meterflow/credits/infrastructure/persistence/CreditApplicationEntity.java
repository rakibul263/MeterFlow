package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditApplicationStatus;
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
@Table(name = "credit_applications")
public class CreditApplicationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "credit_account_id", nullable = false, updatable = false)
    private UUID creditAccountId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "applied_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal appliedAmount;

    @Column(name = "reversed_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal reversedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private CreditApplicationStatus status;

    @Column(name = "ledger_entry_id", nullable = false, updatable = false)
    private UUID ledgerEntryId;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "applied_at", nullable = false, updatable = false)
    private Instant appliedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CreditApplicationEntity() {
    }

    public CreditApplicationEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID creditAccountId,
            UUID invoiceId,
            CurrencyCode currency,
            BigDecimal appliedAmount,
            UUID ledgerEntryId,
            String idempotencyKey,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            Instant appliedAt,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.creditAccountId = creditAccountId;
        this.invoiceId = invoiceId;
        this.currency = currency;
        this.appliedAmount = appliedAmount;
        this.reversedAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.status = CreditApplicationStatus.APPLIED;
        this.ledgerEntryId = ledgerEntryId;
        this.idempotencyKey = idempotencyKey;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.appliedAt = appliedAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public BigDecimal reversibleRemainingAmount() {
        return appliedAmount.subtract(reversedAmount);
    }

    public void recordReversal(BigDecimal amount, Instant now) {
        this.reversedAmount = this.reversedAmount.add(amount);
        this.status = this.reversedAmount.compareTo(this.appliedAmount) == 0
                ? CreditApplicationStatus.REVERSED
                : CreditApplicationStatus.PARTIALLY_REVERSED;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getCreditAccountId() { return creditAccountId; }
    public UUID getInvoiceId() { return invoiceId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getAppliedAmount() { return appliedAmount; }
    public BigDecimal getReversedAmount() { return reversedAmount; }
    public CreditApplicationStatus getStatus() { return status; }
    public UUID getLedgerEntryId() { return ledgerEntryId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getReason() { return reason; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public Instant getAppliedAt() { return appliedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
