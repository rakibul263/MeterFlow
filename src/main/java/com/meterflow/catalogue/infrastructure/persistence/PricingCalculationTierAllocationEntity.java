package com.meterflow.catalogue.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Persisted tier allocation trace row in {@code pricing_calculation_tier_allocations}.
 */
@Entity
@Table(name = "pricing_calculation_tier_allocations")
public class PricingCalculationTierAllocationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "pricing_calculation_line_id", nullable = false, updatable = false)
    private UUID pricingCalculationLineId;

    @Column(name = "tier_index", nullable = false, updatable = false)
    private int tierIndex;

    @Column(name = "lower_bound", nullable = false, precision = 24, scale = 6, updatable = false)
    private BigDecimal lowerBound;

    @Column(name = "upper_bound", precision = 24, scale = 6, updatable = false)
    private BigDecimal upperBound;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 6, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "flat_fee", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal flatFee;

    @Column(name = "allocated_quantity", nullable = false, precision = 24, scale = 6, updatable = false)
    private BigDecimal allocatedQuantity;

    @Column(name = "tier_amount", nullable = false, precision = 24, scale = 10, updatable = false)
    private BigDecimal tierAmount;

    @Column(name = "selected", nullable = false, updatable = false)
    private boolean selected;

    protected PricingCalculationTierAllocationEntity() {
    }

    public PricingCalculationTierAllocationEntity(
            UUID id,
            UUID pricingCalculationLineId,
            int tierIndex,
            BigDecimal lowerBound,
            BigDecimal upperBound,
            BigDecimal unitPrice,
            BigDecimal flatFee,
            BigDecimal allocatedQuantity,
            BigDecimal tierAmount,
            boolean selected
    ) {
        this.id = id;
        this.pricingCalculationLineId = pricingCalculationIdValue(pricingCalculationLineId);
        this.tierIndex = tierIndex;
        this.lowerBound = lowerBound;
        this.upperBound = upperBound;
        this.unitPrice = unitPrice;
        this.flatFee = flatFee;
        this.allocatedQuantity = allocatedQuantity;
        this.tierAmount = tierAmount;
        this.selected = selected;
    }

    private static UUID pricingCalculationIdValue(UUID id) {
        return id;
    }

    public UUID getId() { return id; }
    public UUID getPricingCalculationLineId() { return pricingCalculationLineId; }
    public int getTierIndex() { return tierIndex; }
    public BigDecimal getLowerBound() { return lowerBound; }
    public BigDecimal getUpperBound() { return upperBound; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getFlatFee() { return flatFee; }
    public BigDecimal getAllocatedQuantity() { return allocatedQuantity; }
    public BigDecimal getTierAmount() { return tierAmount; }
    public boolean isSelected() { return selected; }
}
