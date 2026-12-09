package com.meterflow.credits.infrastructure.persistence;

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
@Table(name = "credit_expirations")
public class CreditExpirationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "credit_account_id", nullable = false, updatable = false)
    private UUID creditAccountId;

    @Column(name = "credit_grant_id", nullable = false, updatable = false)
    private UUID creditGrantId;

    @Column(name = "expired_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal expiredAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "expired_at", nullable = false, updatable = false)
    private Instant expiredAt;

    @Column(name = "policy_name", nullable = false, updatable = false, length = 50)
    private String policyName;

    @Column(name = "ledger_entry_id", nullable = false, updatable = false)
    private UUID ledgerEntryId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CreditExpirationEntity() {
    }

    public CreditExpirationEntity(
            UUID id,
            UUID organizationId,
            UUID creditAccountId,
            UUID creditGrantId,
            BigDecimal expiredAmount,
            CurrencyCode currency,
            Instant expiredAt,
            String policyName,
            UUID ledgerEntryId,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.creditAccountId = creditAccountId;
        this.creditGrantId = creditGrantId;
        this.expiredAmount = expiredAmount;
        this.currency = currency;
        this.expiredAt = expiredAt;
        this.policyName = policyName;
        this.ledgerEntryId = ledgerEntryId;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCreditAccountId() { return creditAccountId; }
    public UUID getCreditGrantId() { return creditGrantId; }
    public BigDecimal getExpiredAmount() { return expiredAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public Instant getExpiredAt() { return expiredAt; }
    public String getPolicyName() { return policyName; }
    public UUID getLedgerEntryId() { return ledgerEntryId; }
    public Instant getCreatedAt() { return createdAt; }
}
