package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * JPA entity storing plan-level or component-level minimum monetary commitments in {@code minimum_commitments}.
 */
@Entity
@Table(name = "minimum_commitments")
public class MinimumCommitmentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "pricing_plan_version_id", nullable = false, updatable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "pricing_component_id")
    private UUID pricingComponentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 20)
    private MinimumCommitmentScope scope;

    @Column(name = "minimum_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal minimumAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3)
    private CurrencyCode currency;

    protected MinimumCommitmentEntity() {
    }

    public MinimumCommitmentEntity(
            UUID id,
            UUID pricingPlanVersionId,
            UUID pricingComponentId,
            MinimumCommitmentScope scope,
            BigDecimal minimumAmount,
            CurrencyCode currency
    ) {
        this.id = id;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.pricingComponentId = pricingComponentId;
        this.scope = scope;
        this.minimumAmount = minimumAmount;
        this.currency = currency;
    }

    public UUID getId() { return id; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public UUID getPricingComponentId() { return pricingComponentId; }
    public MinimumCommitmentScope getScope() { return scope; }
    public BigDecimal getMinimumAmount() { return minimumAmount; }
    public CurrencyCode getCurrency() { return currency; }
}
