package com.meterflow.subscription.infrastructure.persistence;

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
 * Immutable persisted mid-cycle proration calculation record in {@code proration_adjustments}.
 */
@Entity
@Table(name = "proration_adjustments")
public class ProrationAdjustmentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "subscription_change_id", nullable = false, updatable = false)
    private UUID subscriptionChangeId;

    @Column(name = "old_plan_version_id", nullable = false, updatable = false)
    private UUID oldPlanVersionId;

    @Column(name = "new_plan_version_id", nullable = false, updatable = false)
    private UUID newPlanVersionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Column(name = "old_recurring_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal oldRecurringAmount;

    @Column(name = "new_recurring_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal newRecurringAmount;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "effective_at", nullable = false, updatable = false)
    private Instant effectiveAt;

    @Column(name = "remaining_duration_seconds", nullable = false, updatable = false)
    private long remainingDurationSeconds;

    @Column(name = "total_duration_seconds", nullable = false, updatable = false)
    private long totalDurationSeconds;

    @Column(name = "proration_fraction", nullable = false, precision = 24, scale = 12, updatable = false)
    private BigDecimal prorationFraction;

    @Column(name = "unused_old_value", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal unusedOldValue;

    @Column(name = "remaining_new_value", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal remainingNewValue;

    @Column(name = "net_adjustment_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal netAdjustmentAmount;

    @Column(name = "rounding_mode", nullable = false, length = 20, updatable = false)
    private String roundingMode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "trace_payload", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> tracePayload;

    @Column(name = "calculated_at", nullable = false, updatable = false)
    private Instant calculatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProrationAdjustmentEntity() {
    }

    public ProrationAdjustmentEntity(
            UUID id,
            UUID organizationId,
            UUID subscriptionId,
            UUID subscriptionChangeId,
            UUID oldPlanVersionId,
            UUID newPlanVersionId,
            CurrencyCode currency,
            BigDecimal oldRecurringAmount,
            BigDecimal newRecurringAmount,
            Instant periodStart,
            Instant periodEnd,
            Instant effectiveAt,
            long remainingDurationSeconds,
            long totalDurationSeconds,
            BigDecimal prorationFraction,
            BigDecimal unusedOldValue,
            BigDecimal remainingNewValue,
            BigDecimal netAdjustmentAmount,
            String roundingMode,
            Map<String, Object> tracePayload,
            Instant calculatedAt,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.subscriptionId = subscriptionId;
        this.subscriptionChangeId = subscriptionChangeId;
        this.oldPlanVersionId = oldPlanVersionId;
        this.newPlanVersionId = newPlanVersionId;
        this.currency = currency;
        this.oldRecurringAmount = oldRecurringAmount;
        this.newRecurringAmount = newRecurringAmount;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.effectiveAt = effectiveAt;
        this.remainingDurationSeconds = remainingDurationSeconds;
        this.totalDurationSeconds = totalDurationSeconds;
        this.prorationFraction = prorationFraction;
        this.unusedOldValue = unusedOldValue;
        this.remainingNewValue = remainingNewValue;
        this.netAdjustmentAmount = netAdjustmentAmount;
        this.roundingMode = roundingMode;
        this.tracePayload = tracePayload == null ? Map.of() : tracePayload;
        this.calculatedAt = calculatedAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionChangeId() { return subscriptionChangeId; }
    public UUID getOldPlanVersionId() { return oldPlanVersionId; }
    public UUID getNewPlanVersionId() { return newPlanVersionId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getOldRecurringAmount() { return oldRecurringAmount; }
    public BigDecimal getNewRecurringAmount() { return newRecurringAmount; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public Instant getEffectiveAt() { return effectiveAt; }
    public long getRemainingDurationSeconds() { return remainingDurationSeconds; }
    public long getTotalDurationSeconds() { return totalDurationSeconds; }
    public BigDecimal getProrationFraction() { return prorationFraction; }
    public BigDecimal getUnusedOldValue() { return unusedOldValue; }
    public BigDecimal getRemainingNewValue() { return remainingNewValue; }
    public BigDecimal getNetAdjustmentAmount() { return netAdjustmentAmount; }
    public String getRoundingMode() { return roundingMode; }
    public Map<String, Object> getTracePayload() { return tracePayload; }
    public Instant getCalculatedAt() { return calculatedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
