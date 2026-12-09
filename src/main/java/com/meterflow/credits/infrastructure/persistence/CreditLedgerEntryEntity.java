package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditLedgerTransactionType;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only immutable financial ledger record persisted in {@code credit_ledger_entries}.
 */
@Entity
@Table(name = "credit_ledger_entries")
public class CreditLedgerEntryEntity {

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
    @Column(name = "transaction_type", nullable = false, updatable = false, length = 30)
    private CreditLedgerTransactionType transactionType;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "signed_wallet_delta", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal signedWalletDelta;

    @Column(name = "balance_after", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal balanceAfter;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "reference_type", nullable = false, updatable = false, length = 50)
    private String referenceType;

    @Column(name = "reference_id", nullable = false, updatable = false)
    private UUID referenceId;

    @Column(name = "reversal_of_entry_id", updatable = false)
    private UUID reversalOfEntryId;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "description", nullable = false, updatable = false, length = 500)
    private String description;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "effective_at", nullable = false, updatable = false)
    private Instant effectiveAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CreditLedgerEntryEntity() {
    }

    public CreditLedgerEntryEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID creditAccountId,
            CreditLedgerTransactionType transactionType,
            BigDecimal amount,
            BigDecimal signedWalletDelta,
            BigDecimal balanceAfter,
            CurrencyCode currency,
            String referenceType,
            UUID referenceId,
            UUID reversalOfEntryId,
            String idempotencyKey,
            String description,
            UUID actorUserId,
            String actorIdentity,
            Instant effectiveAt,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.creditAccountId = creditAccountId;
        this.transactionType = transactionType;
        this.amount = amount;
        this.signedWalletDelta = signedWalletDelta;
        this.balanceAfter = balanceAfter;
        this.currency = currency;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.reversalOfEntryId = reversalOfEntryId;
        this.idempotencyKey = idempotencyKey;
        this.description = description;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.effectiveAt = effectiveAt;
        this.metadata = metadata == null ? Map.of() : metadata;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getCreditAccountId() { return creditAccountId; }
    public CreditLedgerTransactionType getTransactionType() { return transactionType; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getSignedWalletDelta() { return signedWalletDelta; }
    public BigDecimal getBalanceAfter() { return balanceAfter; }
    public CurrencyCode getCurrency() { return currency; }
    public String getReferenceType() { return referenceType; }
    public UUID getReferenceId() { return referenceId; }
    public UUID getReversalOfEntryId() { return reversalOfEntryId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getDescription() { return description; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public Map<String, Object> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}
