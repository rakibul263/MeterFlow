package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditReversalTargetType;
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
@Table(name = "credit_reversals")
public class CreditReversalEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "credit_account_id", nullable = false, updatable = false)
    private UUID creditAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, updatable = false, length = 30)
    private CreditReversalTargetType targetType;

    @Column(name = "target_id", nullable = false, updatable = false)
    private UUID targetId;

    @Column(name = "reversal_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal reversalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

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

    @Column(name = "reversed_at", nullable = false, updatable = false)
    private Instant reversedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CreditReversalEntity() {
    }

    public CreditReversalEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID creditAccountId,
            CreditReversalTargetType targetType,
            UUID targetId,
            BigDecimal reversalAmount,
            CurrencyCode currency,
            UUID ledgerEntryId,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            String idempotencyKey,
            Instant reversedAt,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.creditAccountId = creditAccountId;
        this.targetType = targetType;
        this.targetId = targetId;
        this.reversalAmount = reversalAmount;
        this.currency = currency;
        this.ledgerEntryId = ledgerEntryId;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.idempotencyKey = idempotencyKey;
        this.reversedAt = reversedAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getCreditAccountId() { return creditAccountId; }
    public CreditReversalTargetType getTargetType() { return targetType; }
    public UUID getTargetId() { return targetId; }
    public BigDecimal getReversalAmount() { return reversalAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public UUID getLedgerEntryId() { return ledgerEntryId; }
    public String getReason() { return reason; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getReversedAt() { return reversedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
