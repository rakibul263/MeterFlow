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
@Table(name = "credit_application_allocations")
public class CreditApplicationAllocationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "credit_application_id", nullable = false, updatable = false)
    private UUID creditApplicationId;

    @Column(name = "credit_grant_id", nullable = false, updatable = false)
    private UUID creditGrantId;

    @Column(name = "allocated_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal allocatedAmount;

    @Column(name = "reversed_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal reversedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CreditApplicationAllocationEntity() {
    }

    public CreditApplicationAllocationEntity(
            UUID id,
            UUID creditApplicationId,
            UUID creditGrantId,
            BigDecimal allocatedAmount,
            CurrencyCode currency,
            Instant createdAt
    ) {
        this.id = id;
        this.creditApplicationId = creditApplicationId;
        this.creditGrantId = creditGrantId;
        this.allocatedAmount = allocatedAmount;
        this.reversedAmount = BigDecimal.ZERO.setScale(currency.minorUnitScale());
        this.currency = currency;
        this.createdAt = createdAt;
    }

    public BigDecimal reversibleRemaining() {
        return allocatedAmount.subtract(reversedAmount);
    }

    public void reverse(BigDecimal amount) {
        this.reversedAmount = this.reversedAmount.add(amount);
    }

    public UUID getId() { return id; }
    public UUID getCreditApplicationId() { return creditApplicationId; }
    public UUID getCreditGrantId() { return creditGrantId; }
    public BigDecimal getAllocatedAmount() { return allocatedAmount; }
    public BigDecimal getReversedAmount() { return reversedAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public Instant getCreatedAt() { return createdAt; }
}
