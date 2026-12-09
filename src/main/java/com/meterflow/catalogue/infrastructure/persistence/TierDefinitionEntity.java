package com.meterflow.catalogue.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * JPA entity persisting ordered tier intervals in {@code tier_definitions}.
 */
@Entity
@Table(name = "tier_definitions")
public class TierDefinitionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "pricing_component_id", nullable = false, updatable = false)
    private UUID pricingComponentId;

    @Column(name = "tier_index", nullable = false)
    private int tierIndex;

    @Column(name = "lower_bound", nullable = false, precision = 24, scale = 6)
    private BigDecimal lowerBound;

    @Column(name = "upper_bound", precision = 24, scale = 6)
    private BigDecimal upperBound;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 6)
    private BigDecimal unitPrice;

    @Column(name = "flat_fee", nullable = false, precision = 19, scale = 4)
    private BigDecimal flatFee;

    protected TierDefinitionEntity() {
    }

    public TierDefinitionEntity(
            UUID id,
            UUID pricingComponentId,
            int tierIndex,
            BigDecimal lowerBound,
            BigDecimal upperBound,
            BigDecimal unitPrice,
            BigDecimal flatFee
    ) {
        this.id = id;
        this.pricingComponentId = pricingComponentId;
        this.tierIndex = tierIndex;
        this.lowerBound = lowerBound;
        this.upperBound = upperBound;
        this.unitPrice = unitPrice;
        this.flatFee = flatFee != null ? flatFee : BigDecimal.ZERO;
    }

    public UUID getId() { return id; }
    public UUID getPricingComponentId() { return pricingComponentId; }
    public int getTierIndex() { return tierIndex; }
    public BigDecimal getLowerBound() { return lowerBound; }
    public BigDecimal getUpperBound() { return upperBound; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getFlatFee() { return flatFee; }
}
