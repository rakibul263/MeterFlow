package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.invoicing.api.EstimatedTaxLineResponse;
import com.meterflow.livespend.api.MetricSpendBreakdownItem;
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
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "spend_estimates")
public class SpendEstimateEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "subscription_period_id", nullable = false, updatable = false)
    private UUID subscriptionPeriodId;

    @Column(name = "pricing_plan_id", nullable = false)
    private UUID pricingPlanId;

    @Column(name = "pricing_plan_version_id", nullable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "plan_code", nullable = false, length = 100)
    private String planCode;

    @Column(name = "plan_name", nullable = false, length = 200)
    private String planName;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "billing_period_start", nullable = false)
    private Instant billingPeriodStart;

    @Column(name = "billing_period_end", nullable = false)
    private Instant billingPeriodEnd;

    @Column(name = "estimated_recurring_charges", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedRecurringCharges;

    @Column(name = "estimated_usage_charges", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedUsageCharges;

    @Column(name = "estimated_package_charges", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedPackageCharges;

    @Column(name = "estimated_commitment_impact", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedCommitmentImpact;

    @Column(name = "estimated_proration_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedProrationAmount;

    @Column(name = "estimated_pre_tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedPreTaxAmount;

    @Column(name = "estimated_tax_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedTaxAmount;

    @Column(name = "estimated_total_before_credits", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedTotalBeforeCredits;

    @Column(name = "eligible_credit_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal eligibleCreditBalance;

    @Column(name = "estimated_credit_offset", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedCreditOffset;

    @Column(name = "estimated_amount_due", nullable = false, precision = 19, scale = 4)
    private BigDecimal estimatedAmountDue;

    @Column(name = "tax_determined", nullable = false)
    private boolean taxDetermined;

    @Column(name = "tax_determination_note", length = 500)
    private String taxDeterminationNote;

    @Column(name = "estimate_notice", nullable = false, length = 500)
    private String estimateNotice;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metric_breakdown_json", nullable = false, columnDefinition = "jsonb")
    private List<MetricSpendBreakdownItem> metricBreakdown;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_breakdown_json", nullable = false, columnDefinition = "jsonb")
    private List<EstimatedTaxLineResponse> taxBreakdown;

    @Column(name = "needs_refresh", nullable = false)
    private boolean needsRefresh;

    @Column(name = "dirty_since")
    private Instant dirtySince;

    @Column(name = "last_calculated_at", nullable = false)
    private Instant lastCalculatedAt;

    @Column(name = "refresh_failure_count", nullable = false)
    private int refreshFailureCount;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SpendEstimateEntity() {
    }

    public SpendEstimateEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID pricingPlanId,
            UUID pricingPlanVersionId,
            String planCode,
            String planName,
            int versionNumber,
            CurrencyCode currency,
            Instant billingPeriodStart,
            Instant billingPeriodEnd,
            String estimateNotice,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.subscriptionPeriodId = subscriptionPeriodId;
        this.pricingPlanId = pricingPlanId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.planCode = planCode;
        this.planName = planName;
        this.versionNumber = versionNumber;
        this.currency = currency;
        this.billingPeriodStart = billingPeriodStart;
        this.billingPeriodEnd = billingPeriodEnd;
        this.estimateNotice = estimateNotice;
        this.estimatedRecurringCharges = BigDecimal.ZERO;
        this.estimatedUsageCharges = BigDecimal.ZERO;
        this.estimatedPackageCharges = BigDecimal.ZERO;
        this.estimatedCommitmentImpact = BigDecimal.ZERO;
        this.estimatedProrationAmount = BigDecimal.ZERO;
        this.estimatedPreTaxAmount = BigDecimal.ZERO;
        this.estimatedTaxAmount = BigDecimal.ZERO;
        this.estimatedTotalBeforeCredits = BigDecimal.ZERO;
        this.eligibleCreditBalance = BigDecimal.ZERO;
        this.estimatedCreditOffset = BigDecimal.ZERO;
        this.estimatedAmountDue = BigDecimal.ZERO;
        this.taxDetermined = true;
        this.metricBreakdown = List.of();
        this.taxBreakdown = List.of();
        this.needsRefresh = false;
        this.lastCalculatedAt = now;
        this.refreshFailureCount = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateSnapshot(
            UUID pricingPlanId,
            UUID pricingPlanVersionId,
            String planCode,
            String planName,
            int versionNumber,
            CurrencyCode currency,
            Instant billingPeriodStart,
            Instant billingPeriodEnd,
            BigDecimal estimatedRecurringCharges,
            BigDecimal estimatedUsageCharges,
            BigDecimal estimatedPackageCharges,
            BigDecimal estimatedCommitmentImpact,
            BigDecimal estimatedProrationAmount,
            BigDecimal estimatedPreTaxAmount,
            boolean taxDetermined,
            BigDecimal estimatedTaxAmount,
            String taxDeterminationNote,
            BigDecimal estimatedTotalBeforeCredits,
            BigDecimal eligibleCreditBalance,
            BigDecimal estimatedCreditOffset,
            BigDecimal estimatedAmountDue,
            List<MetricSpendBreakdownItem> metricBreakdown,
            List<EstimatedTaxLineResponse> taxBreakdown,
            String estimateNotice,
            Instant calculatedAt
    ) {
        this.pricingPlanId = pricingPlanId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.planCode = planCode;
        this.planName = planName;
        this.versionNumber = versionNumber;
        this.currency = currency;
        this.billingPeriodStart = billingPeriodStart;
        this.billingPeriodEnd = billingPeriodEnd;
        this.estimatedRecurringCharges = estimatedRecurringCharges;
        this.estimatedUsageCharges = estimatedUsageCharges;
        this.estimatedPackageCharges = estimatedPackageCharges;
        this.estimatedCommitmentImpact = estimatedCommitmentImpact;
        this.estimatedProrationAmount = estimatedProrationAmount;
        this.estimatedPreTaxAmount = estimatedPreTaxAmount;
        this.taxDetermined = taxDetermined;
        this.estimatedTaxAmount = estimatedTaxAmount;
        this.taxDeterminationNote = taxDeterminationNote;
        this.estimatedTotalBeforeCredits = estimatedTotalBeforeCredits;
        this.eligibleCreditBalance = eligibleCreditBalance;
        this.estimatedCreditOffset = estimatedCreditOffset;
        this.estimatedAmountDue = estimatedAmountDue;
        this.metricBreakdown = metricBreakdown != null ? metricBreakdown : List.of();
        this.taxBreakdown = taxBreakdown != null ? taxBreakdown : List.of();
        this.estimateNotice = estimateNotice;
        this.needsRefresh = false;
        this.dirtySince = null;
        this.lastCalculatedAt = calculatedAt;
        this.refreshFailureCount = 0;
        this.lastError = null;
        this.updatedAt = calculatedAt;
    }

    public void recordRefreshFailure(String errorMessage, Instant now) {
        this.refreshFailureCount++;
        this.lastError = errorMessage != null && errorMessage.length() > 500
                ? errorMessage.substring(0, 500)
                : errorMessage;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionPeriodId() { return subscriptionPeriodId; }
    public UUID getPricingPlanId() { return pricingPlanId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public String getPlanCode() { return planCode; }
    public String getPlanName() { return planName; }
    public int getVersionNumber() { return versionNumber; }
    public CurrencyCode getCurrency() { return currency; }
    public Instant getBillingPeriodStart() { return billingPeriodStart; }
    public Instant getBillingPeriodEnd() { return billingPeriodEnd; }
    public BigDecimal getEstimatedRecurringCharges() { return estimatedRecurringCharges; }
    public BigDecimal getEstimatedUsageCharges() { return estimatedUsageCharges; }
    public BigDecimal getEstimatedPackageCharges() { return estimatedPackageCharges; }
    public BigDecimal getEstimatedCommitmentImpact() { return estimatedCommitmentImpact; }
    public BigDecimal getEstimatedProrationAmount() { return estimatedProrationAmount; }
    public BigDecimal getEstimatedPreTaxAmount() { return estimatedPreTaxAmount; }
    public BigDecimal getEstimatedTaxAmount() { return estimatedTaxAmount; }
    public BigDecimal getEstimatedTotalBeforeCredits() { return estimatedTotalBeforeCredits; }
    public BigDecimal getEligibleCreditBalance() { return eligibleCreditBalance; }
    public BigDecimal getEstimatedCreditOffset() { return estimatedCreditOffset; }
    public BigDecimal getEstimatedAmountDue() { return estimatedAmountDue; }
    public boolean isTaxDetermined() { return taxDetermined; }
    public String getTaxDeterminationNote() { return taxDeterminationNote; }
    public String getEstimateNotice() { return estimateNotice; }
    public List<MetricSpendBreakdownItem> getMetricBreakdown() { return metricBreakdown; }
    public List<EstimatedTaxLineResponse> getTaxBreakdown() { return taxBreakdown; }
    public boolean isNeedsRefresh() { return needsRefresh; }
    public Instant getDirtySince() { return dirtySince; }
    public Instant getLastCalculatedAt() { return lastCalculatedAt; }
    public int getRefreshFailureCount() { return refreshFailureCount; }
    public String getLastError() { return lastError; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
