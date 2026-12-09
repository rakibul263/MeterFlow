package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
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
 * Organization-scoped effective-dated tax/VAT rule stored in {@code tax_rules}.
 */
@Entity
@Table(name = "tax_rules")
public class TaxRuleEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "code", nullable = false, length = 64, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_type", nullable = false, length = 30, updatable = false)
    private TaxType taxType;

    @Column(name = "rate_percent", nullable = false, precision = 7, scale = 4)
    private BigDecimal ratePercent;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_mode", nullable = false, length = 20)
    private TaxCalculationMode calculationMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "applies_to_category", nullable = false, length = 30)
    private TaxCategoryScope appliesToCategory;

    @Column(name = "priority_order", nullable = false)
    private int priorityOrder;

    @Column(name = "effective_from", nullable = false, updatable = false)
    private Instant effectiveFrom;

    @Column(name = "effective_to")
    private Instant effectiveTo;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TaxRuleEntity() {
    }

    public TaxRuleEntity(
            UUID id,
            UUID organizationId,
            String code,
            String name,
            String description,
            TaxType taxType,
            BigDecimal ratePercent,
            TaxCalculationMode calculationMode,
            TaxCategoryScope appliesToCategory,
            int priorityOrder,
            Instant effectiveFrom,
            Instant effectiveTo,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.code = code;
        this.name = name;
        this.description = description;
        this.taxType = taxType;
        this.ratePercent = ratePercent;
        this.calculationMode = calculationMode;
        this.appliesToCategory = appliesToCategory;
        this.priorityOrder = priorityOrder;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = effectiveTo;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public void update(
            String name,
            String description,
            BigDecimal ratePercent,
            TaxCalculationMode calculationMode,
            TaxCategoryScope appliesToCategory,
            int priorityOrder,
            Instant effectiveTo,
            boolean active,
            Instant updatedAt
    ) {
        this.name = name;
        this.description = description;
        this.ratePercent = ratePercent;
        this.calculationMode = calculationMode;
        this.appliesToCategory = appliesToCategory;
        this.priorityOrder = priorityOrder;
        this.effectiveTo = effectiveTo;
        this.active = active;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public TaxType getTaxType() { return taxType; }
    public BigDecimal getRatePercent() { return ratePercent; }
    public TaxCalculationMode getCalculationMode() { return calculationMode; }
    public TaxCategoryScope getAppliesToCategory() { return appliesToCategory; }
    public int getPriorityOrder() { return priorityOrder; }
    public Instant getEffectiveFrom() { return effectiveFrom; }
    public Instant getEffectiveTo() { return effectiveTo; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
