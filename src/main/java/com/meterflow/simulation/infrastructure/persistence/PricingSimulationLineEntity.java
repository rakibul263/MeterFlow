package com.meterflow.simulation.infrastructure.persistence;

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

@Entity
@Table(name = "pricing_simulation_lines")
public class PricingSimulationLineEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "simulation_id", nullable = false, updatable = false)
    private UUID simulationId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "line_number", nullable = false, updatable = false)
    private int lineNumber;

    @Column(name = "bucket_key", nullable = false, updatable = false, length = 120)
    private String bucketKey;

    @Column(name = "metric_id", updatable = false)
    private UUID metricId;

    @Column(name = "metric_code", updatable = false, length = 100)
    private String metricCode;

    @Column(name = "metric_name", updatable = false, length = 150)
    private String metricName;

    @Column(name = "usage_aggregation_id", updatable = false)
    private UUID usageAggregationId;

    @Column(name = "original_aggregation_revision", updatable = false)
    private Long originalAggregationRevision;

    @Column(name = "simulated_aggregation_revision", updatable = false)
    private Long simulatedAggregationRevision;

    @Column(name = "aggregated_quantity", updatable = false, precision = 24, scale = 6)
    private BigDecimal aggregatedQuantity;

    @Column(name = "original_component_name", updatable = false, length = 150)
    private String originalComponentName;

    @Column(name = "original_charge_type", updatable = false, length = 40)
    private String originalChargeType;

    @Column(name = "original_rule_summary", updatable = false, length = 500)
    private String originalRuleSummary;

    @Column(name = "original_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalAmount;

    @Column(name = "alternative_component_name", updatable = false, length = 150)
    private String alternativeComponentName;

    @Column(name = "alternative_charge_type", updatable = false, length = 40)
    private String alternativeChargeType;

    @Column(name = "alternative_rule_summary", updatable = false, length = 500)
    private String alternativeRuleSummary;

    @Column(name = "alternative_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal alternativeAmount;

    @Column(name = "difference_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal differenceAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "explanation_reason", nullable = false, updatable = false, length = 500)
    private String explanationReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "line_metadata", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> lineMetadata;

    protected PricingSimulationLineEntity() {
    }

    public PricingSimulationLineEntity(
            UUID id,
            UUID simulationId,
            UUID organizationId,
            int lineNumber,
            String bucketKey,
            UUID metricId,
            String metricCode,
            String metricName,
            UUID usageAggregationId,
            Long originalAggregationRevision,
            Long simulatedAggregationRevision,
            BigDecimal aggregatedQuantity,
            String originalComponentName,
            String originalChargeType,
            String originalRuleSummary,
            BigDecimal originalAmount,
            String alternativeComponentName,
            String alternativeChargeType,
            String alternativeRuleSummary,
            BigDecimal alternativeAmount,
            BigDecimal differenceAmount,
            CurrencyCode currency,
            String explanationReason,
            Map<String, Object> lineMetadata
    ) {
        this.id = id;
        this.simulationId = simulationId;
        this.organizationId = organizationId;
        this.lineNumber = lineNumber;
        this.bucketKey = bucketKey;
        this.metricId = metricId;
        this.metricCode = metricCode;
        this.metricName = metricName;
        this.usageAggregationId = usageAggregationId;
        this.originalAggregationRevision = originalAggregationRevision;
        this.simulatedAggregationRevision = simulatedAggregationRevision;
        this.aggregatedQuantity = aggregatedQuantity;
        this.originalComponentName = originalComponentName;
        this.originalChargeType = originalChargeType;
        this.originalRuleSummary = originalRuleSummary;
        this.originalAmount = originalAmount;
        this.alternativeComponentName = alternativeComponentName;
        this.alternativeChargeType = alternativeChargeType;
        this.alternativeRuleSummary = alternativeRuleSummary;
        this.alternativeAmount = alternativeAmount;
        this.differenceAmount = differenceAmount;
        this.currency = currency;
        this.explanationReason = explanationReason;
        this.lineMetadata = lineMetadata != null ? lineMetadata : Map.of();
    }

    public UUID getId() { return id; }
    public UUID getSimulationId() { return simulationId; }
    public UUID getOrganizationId() { return organizationId; }
    public int getLineNumber() { return lineNumber; }
    public String getBucketKey() { return bucketKey; }
    public UUID getMetricId() { return metricId; }
    public String getMetricCode() { return metricCode; }
    public String getMetricName() { return metricName; }
    public UUID getUsageAggregationId() { return usageAggregationId; }
    public Long getOriginalAggregationRevision() { return originalAggregationRevision; }
    public Long getSimulatedAggregationRevision() { return simulatedAggregationRevision; }
    public BigDecimal getAggregatedQuantity() { return aggregatedQuantity; }
    public String getOriginalComponentName() { return originalComponentName; }
    public String getOriginalChargeType() { return originalChargeType; }
    public String getOriginalRuleSummary() { return originalRuleSummary; }
    public BigDecimal getOriginalAmount() { return originalAmount; }
    public String getAlternativeComponentName() { return alternativeComponentName; }
    public String getAlternativeChargeType() { return alternativeChargeType; }
    public String getAlternativeRuleSummary() { return alternativeRuleSummary; }
    public BigDecimal getAlternativeAmount() { return alternativeAmount; }
    public BigDecimal getDifferenceAmount() { return differenceAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public String getExplanationReason() { return explanationReason; }
    public Map<String, Object> getLineMetadata() { return lineMetadata; }
}
