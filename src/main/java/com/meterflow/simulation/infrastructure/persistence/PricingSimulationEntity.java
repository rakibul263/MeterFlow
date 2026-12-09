package com.meterflow.simulation.infrastructure.persistence;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.simulation.api.SimulationComparisonBasis;
import com.meterflow.simulation.api.SimulationStatus;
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

@Entity
@Table(name = "pricing_simulations")
public class PricingSimulationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    @Column(name = "subscription_period_id", updatable = false)
    private UUID subscriptionPeriodId;

    @Column(name = "original_invoice_id", updatable = false)
    private UUID originalInvoiceId;

    @Column(name = "parent_simulation_id", updatable = false)
    private UUID parentSimulationId;

    @Column(name = "billing_period_start", nullable = false, updatable = false)
    private Instant billingPeriodStart;

    @Column(name = "billing_period_end", nullable = false, updatable = false)
    private Instant billingPeriodEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "granularity", nullable = false, updatable = false, length = 20)
    private WindowGranularity granularity;

    @Column(name = "original_plan_id", updatable = false)
    private UUID originalPlanId;

    @Column(name = "original_plan_version_id", updatable = false)
    private UUID originalPlanVersionId;

    @Column(name = "alternative_plan_id", nullable = false, updatable = false)
    private UUID alternativePlanId;

    @Column(name = "alternative_plan_version_id", nullable = false, updatable = false)
    private UUID alternativePlanVersionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "comparison_basis", nullable = false, updatable = false, length = 40)
    private SimulationComparisonBasis comparisonBasis;

    @Column(name = "tax_comparable", nullable = false, updatable = false)
    private boolean taxComparable;

    @Column(name = "revision_drift_detected", nullable = false, updatable = false)
    private boolean revisionDriftDetected;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_aggregation_revisions", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> sourceAggregationRevisions;

    @Column(name = "original_usage_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalUsageAmount;

    @Column(name = "original_recurring_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalRecurringAmount;

    @Column(name = "original_comparable_subtotal", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalComparableSubtotal;

    @Column(name = "original_tax_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalTaxAmount;

    @Column(name = "original_proration_excluded", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalProrationExcluded;

    @Column(name = "original_invoice_grand_total", updatable = false, precision = 19, scale = 4)
    private BigDecimal originalInvoiceGrandTotal;

    @Column(name = "simulated_usage_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal simulatedUsageAmount;

    @Column(name = "simulated_recurring_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal simulatedRecurringAmount;

    @Column(name = "simulated_comparable_subtotal", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal simulatedComparableSubtotal;

    @Column(name = "simulated_tax_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal simulatedTaxAmount;

    @Column(name = "simulated_total_comparable", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal simulatedTotalComparable;

    @Column(name = "difference_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal differenceAmount;

    @Column(name = "difference_percentage", updatable = false, precision = 12, scale = 4)
    private BigDecimal differencePercentage;

    @Column(name = "calculation_engine_version", nullable = false, updatable = false, length = 40)
    private String calculationEngineVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 20)
    private SimulationStatus status;

    @Column(name = "error_summary", updatable = false, length = 500)
    private String errorSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "explanation_summary", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> explanationSummary;

    @Column(name = "notes", updatable = false, length = 500)
    private String notes;

    @Column(name = "created_by_user_id", updatable = false)
    private UUID createdByUserId;

    @Column(name = "created_by_identity", nullable = false, updatable = false, length = 120)
    private String createdByIdentity;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at", nullable = false, updatable = false)
    private Instant completedAt;

    protected PricingSimulationEntity() {
    }

    public PricingSimulationEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID originalInvoiceId,
            UUID parentSimulationId,
            Instant billingPeriodStart,
            Instant billingPeriodEnd,
            WindowGranularity granularity,
            UUID originalPlanId,
            UUID originalPlanVersionId,
            UUID alternativePlanId,
            UUID alternativePlanVersionId,
            CurrencyCode currency,
            SimulationComparisonBasis comparisonBasis,
            boolean taxComparable,
            boolean revisionDriftDetected,
            Map<String, Object> sourceAggregationRevisions,
            BigDecimal originalUsageAmount,
            BigDecimal originalRecurringAmount,
            BigDecimal originalComparableSubtotal,
            BigDecimal originalTaxAmount,
            BigDecimal originalProrationExcluded,
            BigDecimal originalInvoiceGrandTotal,
            BigDecimal simulatedUsageAmount,
            BigDecimal simulatedRecurringAmount,
            BigDecimal simulatedComparableSubtotal,
            BigDecimal simulatedTaxAmount,
            BigDecimal simulatedTotalComparable,
            BigDecimal differenceAmount,
            BigDecimal differencePercentage,
            String calculationEngineVersion,
            SimulationStatus status,
            String errorSummary,
            Map<String, Object> explanationSummary,
            String notes,
            UUID createdByUserId,
            String createdByIdentity,
            Instant createdAt,
            Instant completedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.subscriptionPeriodId = subscriptionPeriodId;
        this.originalInvoiceId = originalInvoiceId;
        this.parentSimulationId = parentSimulationId;
        this.billingPeriodStart = billingPeriodStart;
        this.billingPeriodEnd = billingPeriodEnd;
        this.granularity = granularity;
        this.originalPlanId = originalPlanId;
        this.originalPlanVersionId = originalPlanVersionId;
        this.alternativePlanId = alternativePlanId;
        this.alternativePlanVersionId = alternativePlanVersionId;
        this.currency = currency;
        this.comparisonBasis = comparisonBasis;
        this.taxComparable = taxComparable;
        this.revisionDriftDetected = revisionDriftDetected;
        this.sourceAggregationRevisions = sourceAggregationRevisions != null ? sourceAggregationRevisions : Map.of();
        this.originalUsageAmount = originalUsageAmount;
        this.originalRecurringAmount = originalRecurringAmount;
        this.originalComparableSubtotal = originalComparableSubtotal;
        this.originalTaxAmount = originalTaxAmount;
        this.originalProrationExcluded = originalProrationExcluded;
        this.originalInvoiceGrandTotal = originalInvoiceGrandTotal;
        this.simulatedUsageAmount = simulatedUsageAmount;
        this.simulatedRecurringAmount = simulatedRecurringAmount;
        this.simulatedComparableSubtotal = simulatedComparableSubtotal;
        this.simulatedTaxAmount = simulatedTaxAmount;
        this.simulatedTotalComparable = simulatedTotalComparable;
        this.differenceAmount = differenceAmount;
        this.differencePercentage = differencePercentage;
        this.calculationEngineVersion = calculationEngineVersion;
        this.status = status;
        this.errorSummary = errorSummary;
        this.explanationSummary = explanationSummary != null ? explanationSummary : Map.of();
        this.notes = notes;
        this.createdByUserId = createdByUserId;
        this.createdByIdentity = createdByIdentity;
        this.createdAt = createdAt;
        this.completedAt = completedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionPeriodId() { return subscriptionPeriodId; }
    public UUID getOriginalInvoiceId() { return originalInvoiceId; }
    public UUID getParentSimulationId() { return parentSimulationId; }
    public Instant getBillingPeriodStart() { return billingPeriodStart; }
    public Instant getBillingPeriodEnd() { return billingPeriodEnd; }
    public WindowGranularity getGranularity() { return granularity; }
    public UUID getOriginalPlanId() { return originalPlanId; }
    public UUID getOriginalPlanVersionId() { return originalPlanVersionId; }
    public UUID getAlternativePlanId() { return alternativePlanId; }
    public UUID getAlternativePlanVersionId() { return alternativePlanVersionId; }
    public CurrencyCode getCurrency() { return currency; }
    public SimulationComparisonBasis getComparisonBasis() { return comparisonBasis; }
    public boolean isTaxComparable() { return taxComparable; }
    public boolean isRevisionDriftDetected() { return revisionDriftDetected; }
    public Map<String, Object> getSourceAggregationRevisions() { return sourceAggregationRevisions; }
    public BigDecimal getOriginalUsageAmount() { return originalUsageAmount; }
    public BigDecimal getOriginalRecurringAmount() { return originalRecurringAmount; }
    public BigDecimal getOriginalComparableSubtotal() { return originalComparableSubtotal; }
    public BigDecimal getOriginalTaxAmount() { return originalTaxAmount; }
    public BigDecimal getOriginalProrationExcluded() { return originalProrationExcluded; }
    public BigDecimal getOriginalInvoiceGrandTotal() { return originalInvoiceGrandTotal; }
    public BigDecimal getSimulatedUsageAmount() { return simulatedUsageAmount; }
    public BigDecimal getSimulatedRecurringAmount() { return simulatedRecurringAmount; }
    public BigDecimal getSimulatedComparableSubtotal() { return simulatedComparableSubtotal; }
    public BigDecimal getSimulatedTaxAmount() { return simulatedTaxAmount; }
    public BigDecimal getSimulatedTotalComparable() { return simulatedTotalComparable; }
    public BigDecimal getDifferenceAmount() { return differenceAmount; }
    public BigDecimal getDifferencePercentage() { return differencePercentage; }
    public String getCalculationEngineVersion() { return calculationEngineVersion; }
    public SimulationStatus getStatus() { return status; }
    public String getErrorSummary() { return errorSummary; }
    public Map<String, Object> getExplanationSummary() { return explanationSummary; }
    public String getNotes() { return notes; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public String getCreatedByIdentity() { return createdByIdentity; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCompletedAt() { return completedAt; }
}
