package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditGrantCategory;
import com.meterflow.credits.api.CreditGrantSourceType;
import com.meterflow.credits.api.CreditGrantStatus;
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

/**
 * FEFO-trackable credit grant or confirmed prepaid funding source persisted in {@code credit_grants}.
 */
@Entity
@Table(name = "credit_grants")
public class CreditGrantEntity {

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
    @Column(name = "source_type", nullable = false, updatable = false, length = 30)
    private CreditGrantSourceType sourceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, updatable = false, length = 30)
    private CreditGrantCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "original_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalAmount;

    @Column(name = "remaining_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal remainingAmount;

    @Column(name = "expired_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal expiredAmount;

    @Column(name = "reversed_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal reversedAmount;

    @Column(name = "expires_at", updatable = false)
    private Instant expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private CreditGrantStatus status;

    @Column(name = "external_funding_ref", updatable = false, length = 150)
    private String externalFundingRef;

    @Column(name = "external_confirmed", nullable = false, updatable = false)
    private boolean externalConfirmed;

    @Column(name = "reference_id", updatable = false)
    private UUID referenceId;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CreditGrantEntity() {
    }

    public CreditGrantEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID creditAccountId,
            CreditGrantSourceType sourceType,
            CreditGrantCategory category,
            CurrencyCode currency,
            BigDecimal originalAmount,
            Instant expiresAt,
            String externalFundingRef,
            boolean externalConfirmed,
            UUID referenceId,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.creditAccountId = creditAccountId;
        this.sourceType = sourceType;
        this.category = category;
        this.currency = currency;
        this.originalAmount = originalAmount;
        this.remainingAmount = originalAmount;
        this.expiredAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.reversedAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.expiresAt = expiresAt;
        this.status = CreditGrantStatus.ACTIVE;
        this.externalFundingRef = externalFundingRef;
        this.externalConfirmed = externalConfirmed;
        this.referenceId = referenceId;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void consume(BigDecimal amount, Instant now) {
        this.remainingAmount = this.remainingAmount.subtract(amount);
        if (this.remainingAmount.compareTo(BigDecimal.ZERO) == 0) {
            this.status = CreditGrantStatus.DEPLETED;
        }
        this.updatedAt = now;
    }

    public void restoreFromReversedApplication(BigDecimal amount, Instant now) {
        this.remainingAmount = this.remainingAmount.add(amount);
        if (this.status == CreditGrantStatus.DEPLETED && this.remainingAmount.compareTo(BigDecimal.ZERO) > 0) {
            this.status = CreditGrantStatus.ACTIVE;
        }
        this.updatedAt = now;
    }

    public void expireRemaining(Instant now) {
        BigDecimal rem = this.remainingAmount;
        this.expiredAmount = this.expiredAmount.add(rem);
        this.remainingAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.status = this.expiredAmount.compareTo(this.originalAmount) == 0
                ? CreditGrantStatus.EXPIRED
                : CreditGrantStatus.PARTIALLY_EXPIRED;
        this.updatedAt = now;
    }

    public void reverseUnused(BigDecimal amount, Instant now) {
        this.reversedAmount = this.reversedAmount.add(amount);
        this.remainingAmount = this.remainingAmount.subtract(amount);
        if (this.remainingAmount.compareTo(BigDecimal.ZERO) == 0 && this.reversedAmount.compareTo(this.originalAmount) == 0) {
            this.status = CreditGrantStatus.REVERSED;
        } else if (this.remainingAmount.compareTo(BigDecimal.ZERO) == 0) {
            this.status = CreditGrantStatus.DEPLETED;
        }
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getCreditAccountId() { return creditAccountId; }
    public CreditGrantSourceType getSourceType() { return sourceType; }
    public CreditGrantCategory getCategory() { return category; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getOriginalAmount() { return originalAmount; }
    public BigDecimal getRemainingAmount() { return remainingAmount; }
    public BigDecimal getExpiredAmount() { return expiredAmount; }
    public BigDecimal getReversedAmount() { return reversedAmount; }
    public Instant getExpiresAt() { return expiresAt; }
    public CreditGrantStatus getStatus() { return status; }
    public String getExternalFundingRef() { return externalFundingRef; }
    public boolean isExternalConfirmed() { return externalConfirmed; }
    public UUID getReferenceId() { return referenceId; }
    public String getReason() { return reason; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
