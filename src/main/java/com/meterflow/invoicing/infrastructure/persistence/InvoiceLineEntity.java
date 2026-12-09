package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.InvoiceLineType;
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
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Traceable line item persisted in {@code invoice_lines}.
 */
@Entity
@Table(name = "invoice_lines")
public class InvoiceLineEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "line_number", nullable = false, updatable = false)
    private int lineNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "line_type", nullable = false, length = 30, updatable = false)
    private InvoiceLineType lineType;

    @Column(name = "description", nullable = false, length = 255, updatable = false)
    private String description;

    @Column(name = "metric_id", updatable = false)
    private UUID metricId;

    @Column(name = "metric_code", length = 100, updatable = false)
    private String metricCode;

    @Column(name = "pricing_component_id", updatable = false)
    private UUID pricingComponentId;

    @Column(name = "pricing_plan_version_id", updatable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "pricing_calculation_id", updatable = false)
    private UUID pricingCalculationId;

    @Column(name = "pricing_calculation_line_id", updatable = false)
    private UUID pricingCalculationLineId;

    @Column(name = "usage_aggregation_id", updatable = false)
    private UUID usageAggregationId;

    @Column(name = "usage_aggregation_revision", updatable = false)
    private Long usageAggregationRevision;

    @Column(name = "proration_adjustment_id", updatable = false)
    private UUID prorationAdjustmentId;

    @Column(name = "quantity", precision = 24, scale = 6, updatable = false)
    private BigDecimal quantity;

    @Column(name = "free_allowance_deducted", precision = 24, scale = 6, updatable = false)
    private BigDecimal freeAllowanceDeducted;

    @Column(name = "billable_quantity", precision = 24, scale = 6, updatable = false)
    private BigDecimal billableQuantity;

    @Column(name = "unit_price", precision = 19, scale = 6, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "gross_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal grossAmount;

    @Column(name = "taxable", nullable = false, updatable = false)
    private boolean taxable;

    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal taxAmount;

    @Column(name = "net_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal netAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calculation_metadata", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> calculationMetadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected InvoiceLineEntity() {
    }

    public InvoiceLineEntity(
            UUID id,
            UUID invoiceId,
            UUID organizationId,
            int lineNumber,
            InvoiceLineType lineType,
            String description,
            UUID metricId,
            String metricCode,
            UUID pricingComponentId,
            UUID pricingPlanVersionId,
            UUID pricingCalculationId,
            UUID pricingCalculationLineId,
            UUID usageAggregationId,
            Long usageAggregationRevision,
            UUID prorationAdjustmentId,
            BigDecimal quantity,
            BigDecimal freeAllowanceDeducted,
            BigDecimal billableQuantity,
            BigDecimal unitPrice,
            BigDecimal grossAmount,
            boolean taxable,
            BigDecimal taxAmount,
            BigDecimal netAmount,
            CurrencyCode currency,
            Map<String, Object> calculationMetadata,
            Instant createdAt
    ) {
        this.id = id;
        this.invoiceId = invoiceId;
        this.organizationId = organizationId;
        this.lineNumber = lineNumber;
        this.lineType = lineType;
        this.description = description;
        this.metricId = metricId;
        this.metricCode = metricCode;
        this.pricingComponentId = pricingComponentId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.pricingCalculationId = pricingCalculationId;
        this.pricingCalculationLineId = pricingCalculationLineId;
        this.usageAggregationId = usageAggregationId;
        this.usageAggregationRevision = usageAggregationRevision;
        this.prorationAdjustmentId = prorationAdjustmentId;
        this.quantity = quantity;
        this.freeAllowanceDeducted = freeAllowanceDeducted;
        this.billableQuantity = billableQuantity;
        this.unitPrice = unitPrice;
        this.grossAmount = grossAmount;
        this.taxable = taxable;
        this.taxAmount = taxAmount;
        this.netAmount = netAmount;
        this.currency = currency;
        this.calculationMetadata = calculationMetadata == null ? Map.of() : calculationMetadata;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getOrganizationId() { return organizationId; }
    public int getLineNumber() { return lineNumber; }
    public InvoiceLineType getLineType() { return lineType; }
    public String getDescription() { return description; }
    public UUID getMetricId() { return metricId; }
    public String getMetricCode() { return metricCode; }
    public UUID getPricingComponentId() { return pricingComponentId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public UUID getPricingCalculationId() { return pricingCalculationId; }
    public UUID getPricingCalculationLineId() { return pricingCalculationLineId; }
    public UUID getUsageAggregationId() { return usageAggregationId; }
    public Long getUsageAggregationRevision() { return usageAggregationRevision; }
    public UUID getProrationAdjustmentId() { return prorationAdjustmentId; }
    public BigDecimal getQuantity() { return quantity; }
    public BigDecimal getFreeAllowanceDeducted() { return freeAllowanceDeducted; }
    public BigDecimal getBillableQuantity() { return billableQuantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getGrossAmount() { return grossAmount; }
    public boolean isTaxable() { return taxable; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getNetAmount() { return netAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public Map<String, Object> getCalculationMetadata() { return calculationMetadata; }
    public Instant getCreatedAt() { return createdAt; }
}
