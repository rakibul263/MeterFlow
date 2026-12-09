package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable component calculation line persisted in {@code pricing_calculation_lines}.
 */
@Entity
@Table(name = "pricing_calculation_lines")
public class PricingCalculationLineEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "pricing_calculation_id", nullable = false, updatable = false)
    private UUID pricingCalculationId;

    @Column(name = "pricing_component_id", nullable = false, updatable = false)
    private UUID pricingComponentId;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    @Column(name = "component_name_snapshot", nullable = false, length = 150, updatable = false)
    private String componentNameSnapshot;

    @Column(name = "charge_type", nullable = false, length = 60, updatable = false)
    private String chargeType;

    @Column(name = "metric_id", updatable = false)
    private UUID metricId;

    @Column(name = "metric_code", length = 100, updatable = false)
    private String metricCode;

    @Column(name = "aggregation_id", updatable = false)
    private UUID aggregationId;

    @Column(name = "aggregation_revision", updatable = false)
    private Long aggregationRevision;

    @Column(name = "original_quantity", nullable = false, precision = 24, scale = 6, updatable = false)
    private BigDecimal originalQuantity;

    @Column(name = "free_allowance_quantity", nullable = false, precision = 24, scale = 6, updatable = false)
    private BigDecimal freeAllowanceQuantity;

    @Column(name = "consumed_allowance_quantity", nullable = false, precision = 24, scale = 6, updatable = false)
    private BigDecimal consumedAllowanceQuantity;

    @Column(name = "billable_quantity", nullable = false, precision = 24, scale = 6, updatable = false)
    private BigDecimal billableQuantity;

    @Column(name = "unit_price", precision = 19, scale = 6, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "package_size", precision = 24, scale = 6, updatable = false)
    private BigDecimal packageSize;

    @Enumerated(EnumType.STRING)
    @Column(name = "package_rounding_policy", length = 30, updatable = false)
    private PackageRoundingPolicy packageRoundingPolicy;

    @Column(name = "packages_charged", precision = 24, scale = 6, updatable = false)
    private BigDecimal packagesCharged;

    @Column(name = "minimum_commitment_amount", precision = 19, scale = 4, updatable = false)
    private BigDecimal minimumCommitmentAmount;

    @Column(name = "commitment_top_up_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal commitmentTopUpAmount;

    @Column(name = "pre_rounding_amount", nullable = false, precision = 24, scale = 10, updatable = false)
    private BigDecimal preRoundingAmount;

    @Column(name = "final_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal finalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Column(name = "rounding_mode", nullable = false, length = 20, updatable = false)
    private String roundingMode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "trace_payload", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> tracePayload;

    protected PricingCalculationLineEntity() {
    }

    public PricingCalculationLineEntity(
            UUID id,
            UUID pricingCalculationId,
            UUID pricingComponentId,
            int sortOrder,
            String componentNameSnapshot,
            String chargeType,
            UUID metricId,
            String metricCode,
            UUID aggregationId,
            Long aggregationRevision,
            BigDecimal originalQuantity,
            BigDecimal freeAllowanceQuantity,
            BigDecimal consumedAllowanceQuantity,
            BigDecimal billableQuantity,
            BigDecimal unitPrice,
            BigDecimal packageSize,
            PackageRoundingPolicy packageRoundingPolicy,
            BigDecimal packagesCharged,
            BigDecimal minimumCommitmentAmount,
            BigDecimal commitmentTopUpAmount,
            BigDecimal preRoundingAmount,
            BigDecimal finalAmount,
            CurrencyCode currency,
            String roundingMode,
            Map<String, Object> tracePayload
    ) {
        this.id = id;
        this.pricingCalculationId = pricingCalculationId;
        this.pricingComponentId = pricingComponentId;
        this.sortOrder = sortOrder;
        this.componentNameSnapshot = componentNameSnapshot;
        this.chargeType = chargeType;
        this.metricId = metricId;
        this.metricCode = metricCode;
        this.aggregationId = aggregationId;
        this.aggregationRevision = aggregationRevision;
        this.originalQuantity = originalQuantity;
        this.freeAllowanceQuantity = freeAllowanceQuantity;
        this.consumedAllowanceQuantity = consumedAllowanceQuantity;
        this.billableQuantity = billableQuantity;
        this.unitPrice = unitPrice;
        this.packageSize = packageSize;
        this.packageRoundingPolicy = packageRoundingPolicy;
        this.packagesCharged = packagesCharged;
        this.minimumCommitmentAmount = minimumCommitmentAmount;
        this.commitmentTopUpAmount = commitmentTopUpAmount;
        this.preRoundingAmount = preRoundingAmount;
        this.finalAmount = finalAmount;
        this.currency = currency;
        this.roundingMode = roundingMode;
        this.tracePayload = tracePayload == null ? Map.of() : tracePayload;
    }

    public UUID getId() { return id; }
    public UUID getPricingCalculationId() { return pricingCalculationId; }
    public UUID getPricingComponentId() { return pricingComponentId; }
    public int getSortOrder() { return sortOrder; }
    public String getComponentNameSnapshot() { return componentNameSnapshot; }
    public String getChargeType() { return chargeType; }
    public UUID getMetricId() { return metricId; }
    public String getMetricCode() { return metricCode; }
    public UUID getAggregationId() { return aggregationId; }
    public Long getAggregationRevision() { return aggregationRevision; }
    public BigDecimal getOriginalQuantity() { return originalQuantity; }
    public BigDecimal getFreeAllowanceQuantity() { return freeAllowanceQuantity; }
    public BigDecimal getConsumedAllowanceQuantity() { return consumedAllowanceQuantity; }
    public BigDecimal getBillableQuantity() { return billableQuantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getPackageSize() { return packageSize; }
    public PackageRoundingPolicy getPackageRoundingPolicy() { return packageRoundingPolicy; }
    public BigDecimal getPackagesCharged() { return packagesCharged; }
    public BigDecimal getMinimumCommitmentAmount() { return minimumCommitmentAmount; }
    public BigDecimal getCommitmentTopUpAmount() { return commitmentTopUpAmount; }
    public BigDecimal getPreRoundingAmount() { return preRoundingAmount; }
    public BigDecimal getFinalAmount() { return finalAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public String getRoundingMode() { return roundingMode; }
    public Map<String, Object> getTracePayload() { return tracePayload; }
}
