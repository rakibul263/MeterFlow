package com.meterflow.catalogue.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity representing a charge component attached to a pricing plan version.
 */
@Entity
@Table(name = "pricing_components")
public class PricingComponentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "pricing_plan_version_id", nullable = false, updatable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "charge_type", nullable = false, length = 60)
    private String chargeType;

    @Column(name = "metric_id")
    private UUID metricId;

    @Column(name = "metric_code", length = 100)
    private String metricCode;

    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "proratable", nullable = false)
    private boolean proratable;

    @Column(name = "taxable", nullable = false)
    private boolean taxable;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PricingComponentEntity() {
    }

    public PricingComponentEntity(
            UUID id,
            UUID organizationId,
            UUID pricingPlanVersionId,
            String chargeType,
            UUID metricId,
            String metricCode,
            String displayName,
            String description,
            int sortOrder,
            boolean proratable,
            boolean taxable,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.chargeType = chargeType;
        this.metricId = metricId;
        this.metricCode = metricCode;
        this.displayName = displayName;
        this.description = description;
        this.sortOrder = sortOrder;
        this.proratable = proratable;
        this.taxable = taxable;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public String getChargeType() { return chargeType; }
    public UUID getMetricId() { return metricId; }
    public String getMetricCode() { return metricCode; }
    public String getDisplayName() { return displayName; }
    public String getDescription() { return description; }
    public int getSortOrder() { return sortOrder; }
    public boolean isProratable() { return proratable; }
    public boolean isTaxable() { return taxable; }
    public Instant getCreatedAt() { return createdAt; }
}
