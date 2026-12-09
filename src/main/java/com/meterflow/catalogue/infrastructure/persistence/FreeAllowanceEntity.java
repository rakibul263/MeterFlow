package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.metering.api.WindowGranularity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * JPA entity persisting component free allowance configurations in {@code free_allowances}.
 */
@Entity
@Table(name = "free_allowances")
public class FreeAllowanceEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "pricing_component_id", nullable = false, updatable = false)
    private UUID pricingComponentId;

    @Column(name = "allowance_quantity", nullable = false, precision = 24, scale = 6)
    private BigDecimal allowanceQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "window_granularity", nullable = false, length = 20)
    private WindowGranularity windowGranularity;

    @Column(name = "rollover_allowed", nullable = false)
    private boolean rolloverAllowed;

    protected FreeAllowanceEntity() {
    }

    public FreeAllowanceEntity(
            UUID id,
            UUID pricingComponentId,
            BigDecimal allowanceQuantity,
            WindowGranularity windowGranularity,
            boolean rolloverAllowed
    ) {
        this.id = id;
        this.pricingComponentId = pricingComponentId;
        this.allowanceQuantity = allowanceQuantity;
        this.windowGranularity = windowGranularity;
        this.rolloverAllowed = rolloverAllowed;
    }

    public UUID getId() { return id; }
    public UUID getPricingComponentId() { return pricingComponentId; }
    public BigDecimal getAllowanceQuantity() { return allowanceQuantity; }
    public WindowGranularity getWindowGranularity() { return windowGranularity; }
    public boolean isRolloverAllowed() { return rolloverAllowed; }
}
