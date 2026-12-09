package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable persisted pricing calculation header with configuration snapshots in {@code pricing_calculations}.
 */
@Entity
@Table(name = "pricing_calculations")
public class PricingCalculationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "pricing_plan_id", nullable = false, updatable = false)
    private UUID pricingPlanId;

    @Column(name = "pricing_plan_version_id", nullable = false, updatable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "plan_code_snapshot", nullable = false, length = 80, updatable = false)
    private String planCodeSnapshot;

    @Column(name = "plan_name_snapshot", nullable = false, length = 150, updatable = false)
    private String planNameSnapshot;

    @Column(name = "plan_version_number_snapshot", nullable = false, updatable = false)
    private int planVersionNumberSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "granularity", nullable = false, length = 20, updatable = false)
    private WindowGranularity granularity;

    @Column(name = "window_start", nullable = false, updatable = false)
    private Instant windowStart;

    @Column(name = "window_end", nullable = false, updatable = false)
    private Instant windowEnd;

    @Column(name = "subtotal_before_commitment", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal subtotalBeforeCommitment;

    @Column(name = "minimum_commitment_amount", precision = 19, scale = 4, updatable = false)
    private BigDecimal minimumCommitmentAmount;

    @Column(name = "commitment_top_up_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal commitmentTopUpAmount;

    @Column(name = "pre_rounding_total", nullable = false, precision = 24, scale = 10, updatable = false)
    private BigDecimal preRoundingTotal;

    @Column(name = "final_total_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal finalTotalAmount;

    @Column(name = "rounding_mode", nullable = false, length = 20, updatable = false)
    private String roundingMode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "trace_summary", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> traceSummary;

    @Column(name = "calculated_by_user_id", updatable = false)
    private UUID calculatedByUserId;

    @Column(name = "calculated_at", nullable = false, updatable = false)
    private Instant calculatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected PricingCalculationEntity() {
    }

    public PricingCalculationEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID pricingPlanId,
            UUID pricingPlanVersionId,
            String planCodeSnapshot,
            String planNameSnapshot,
            int planVersionNumberSnapshot,
            CurrencyCode currency,
            WindowGranularity granularity,
            Instant windowStart,
            Instant windowEnd,
            BigDecimal subtotalBeforeCommitment,
            BigDecimal minimumCommitmentAmount,
            BigDecimal commitmentTopUpAmount,
            BigDecimal preRoundingTotal,
            BigDecimal finalTotalAmount,
            String roundingMode,
            Map<String, Object> traceSummary,
            UUID calculatedByUserId,
            Instant calculatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.pricingPlanId = pricingPlanId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.planCodeSnapshot = planCodeSnapshot;
        this.planNameSnapshot = planNameSnapshot;
        this.planVersionNumberSnapshot = planVersionNumberSnapshot;
        this.currency = currency;
        this.granularity = granularity;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.subtotalBeforeCommitment = subtotalBeforeCommitment;
        this.minimumCommitmentAmount = minimumCommitmentAmount;
        this.commitmentTopUpAmount = commitmentTopUpAmount;
        this.preRoundingTotal = preRoundingTotal;
        this.finalTotalAmount = finalTotalAmount;
        this.roundingMode = roundingMode;
        this.traceSummary = traceSummary == null ? Map.of() : traceSummary;
        this.calculatedByUserId = calculatedByUserId;
        this.calculatedAt = calculatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getPricingPlanId() { return pricingPlanId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public String getPlanCodeSnapshot() { return planCodeSnapshot; }
    public String getPlanNameSnapshot() { return planNameSnapshot; }
    public int getPlanVersionNumberSnapshot() { return planVersionNumberSnapshot; }
    public CurrencyCode getCurrency() { return currency; }
    public WindowGranularity getGranularity() { return granularity; }
    public Instant getWindowStart() { return windowStart; }
    public Instant getWindowEnd() { return windowEnd; }
    public BigDecimal getSubtotalBeforeCommitment() { return subtotalBeforeCommitment; }
    public BigDecimal getMinimumCommitmentAmount() { return minimumCommitmentAmount; }
    public BigDecimal getCommitmentTopUpAmount() { return commitmentTopUpAmount; }
    public BigDecimal getPreRoundingTotal() { return preRoundingTotal; }
    public BigDecimal getFinalTotalAmount() { return finalTotalAmount; }
    public String getRoundingMode() { return roundingMode; }
    public Map<String, Object> getTraceSummary() { return traceSummary; }
    public UUID getCalculatedByUserId() { return calculatedByUserId; }
    public Instant getCalculatedAt() { return calculatedAt; }
    public long getVersion() { return version; }
}
