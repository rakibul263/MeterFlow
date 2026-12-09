package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditAccountStatus;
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
 * Customer currency-scoped credit account header projecting ledger totals inside {@code credit_accounts}.
 */
@Entity
@Table(name = "credit_accounts")
public class CreditAccountEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CreditAccountStatus status;

    @Column(name = "available_balance_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal availableBalanceAmount;

    @Column(name = "granted_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal grantedTotalAmount;

    @Column(name = "purchased_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal purchasedTotalAmount;

    @Column(name = "applied_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal appliedTotalAmount;

    @Column(name = "reversed_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal reversedTotalAmount;

    @Column(name = "expired_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal expiredTotalAmount;

    @Column(name = "adjusted_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal adjustedTotalAmount;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CreditAccountEntity() {
    }

    public CreditAccountEntity(UUID id, UUID organizationId, UUID customerId, CurrencyCode currency, Instant now) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.currency = currency;
        this.status = CreditAccountStatus.ACTIVE;
        this.availableBalanceAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.grantedTotalAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.purchasedTotalAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.appliedTotalAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.reversedTotalAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.expiredTotalAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.adjustedTotalAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void applyGrant(BigDecimal amount, Instant now) {
        this.grantedTotalAmount = this.grantedTotalAmount.add(amount);
        this.availableBalanceAmount = this.availableBalanceAmount.add(amount);
        this.updatedAt = now;
    }

    public void applyPurchase(BigDecimal amount, Instant now) {
        this.purchasedTotalAmount = this.purchasedTotalAmount.add(amount);
        this.availableBalanceAmount = this.availableBalanceAmount.add(amount);
        this.updatedAt = now;
    }

    public void applyCreditUsage(BigDecimal amount, Instant now) {
        this.appliedTotalAmount = this.appliedTotalAmount.add(amount);
        this.availableBalanceAmount = this.availableBalanceAmount.subtract(amount);
        this.updatedAt = now;
    }

    public void applyExpiration(BigDecimal amount, Instant now) {
        this.expiredTotalAmount = this.expiredTotalAmount.add(amount);
        this.availableBalanceAmount = this.availableBalanceAmount.subtract(amount);
        this.updatedAt = now;
    }

    public void applyReversal(BigDecimal walletDelta, Instant now) {
        this.reversedTotalAmount = this.reversedTotalAmount.add(walletDelta);
        this.availableBalanceAmount = this.availableBalanceAmount.add(walletDelta);
        this.updatedAt = now;
    }

    public void applyAdjustment(BigDecimal walletDelta, Instant now) {
        this.adjustedTotalAmount = this.adjustedTotalAmount.add(walletDelta);
        this.availableBalanceAmount = this.availableBalanceAmount.add(walletDelta);
        this.updatedAt = now;
    }

    public void transitionStatus(CreditAccountStatus nextStatus, Instant now) {
        this.status = nextStatus;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public CurrencyCode getCurrency() { return currency; }
    public CreditAccountStatus getStatus() { return status; }
    public BigDecimal getAvailableBalanceAmount() { return availableBalanceAmount; }
    public BigDecimal getGrantedTotalAmount() { return grantedTotalAmount; }
    public BigDecimal getPurchasedTotalAmount() { return purchasedTotalAmount; }
    public BigDecimal getAppliedTotalAmount() { return appliedTotalAmount; }
    public BigDecimal getReversedTotalAmount() { return reversedTotalAmount; }
    public BigDecimal getExpiredTotalAmount() { return expiredTotalAmount; }
    public BigDecimal getAdjustedTotalAmount() { return adjustedTotalAmount; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
