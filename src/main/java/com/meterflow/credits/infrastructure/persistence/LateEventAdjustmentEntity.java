package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.LateEventAdjustmentDirection;
import com.meterflow.credits.api.LateEventAdjustmentStatus;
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

@Entity
@Table(name = "late_event_adjustments")
public class LateEventAdjustmentEntity {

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

    @Column(name = "original_invoice_id", nullable = false, updatable = false)
    private UUID originalInvoiceId;

    @Column(name = "original_pricing_plan_version_id", nullable = false, updatable = false)
    private UUID originalPricingPlanVersionId;

    @Column(name = "original_pricing_calculation_id", updatable = false)
    private UUID originalPricingCalculationId;

    @Column(name = "resulting_pricing_calculation_id", updatable = false)
    private UUID resultingPricingCalculationId;

    @Column(name = "aggregation_revision_signature", nullable = false, updatable = false, length = 200)
    private String aggregationRevisionSignature;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "original_subtotal", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalSubtotal;

    @Column(name = "recalculated_subtotal", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal recalculatedSubtotal;

    @Column(name = "net_subtotal_delta", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal netSubtotalDelta;

    @Column(name = "tax_delta", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal taxDelta;

    @Column(name = "net_total_delta", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal netTotalDelta;

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_direction", nullable = false, updatable = false, length = 10)
    private LateEventAdjustmentDirection adjustmentDirection;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private LateEventAdjustmentStatus status;

    @Column(name = "resulting_credit_note_id")
    private UUID resultingCreditNoteId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_payload", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> evidencePayload;

    @Column(name = "detected_at", nullable = false, updatable = false)
    private Instant detectedAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LateEventAdjustmentEntity() {
    }

    public LateEventAdjustmentEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID originalInvoiceId,
            UUID originalPricingPlanVersionId,
            UUID originalPricingCalculationId,
            UUID resultingPricingCalculationId,
            String aggregationRevisionSignature,
            CurrencyCode currency,
            BigDecimal originalSubtotal,
            BigDecimal recalculatedSubtotal,
            BigDecimal netSubtotalDelta,
            BigDecimal taxDelta,
            BigDecimal netTotalDelta,
            LateEventAdjustmentDirection adjustmentDirection,
            LateEventAdjustmentStatus status,
            Map<String, Object> evidencePayload,
            Instant detectedAt,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.subscriptionPeriodId = subscriptionPeriodId;
        this.originalInvoiceId = originalInvoiceId;
        this.originalPricingPlanVersionId = originalPricingPlanVersionId;
        this.originalPricingCalculationId = originalPricingCalculationId;
        this.resultingPricingCalculationId = resultingPricingCalculationId;
        this.aggregationRevisionSignature = aggregationRevisionSignature;
        this.currency = currency;
        this.originalSubtotal = originalSubtotal;
        this.recalculatedSubtotal = recalculatedSubtotal;
        this.netSubtotalDelta = netSubtotalDelta;
        this.taxDelta = taxDelta;
        this.netTotalDelta = netTotalDelta;
        this.adjustmentDirection = adjustmentDirection;
        this.status = status;
        this.evidencePayload = evidencePayload == null ? Map.of() : evidencePayload;
        this.detectedAt = detectedAt;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markAppliedToCreditNote(UUID creditNoteId, Instant now) {
        this.resultingCreditNoteId = creditNoteId;
        this.status = LateEventAdjustmentStatus.APPLIED_TO_CREDIT_NOTE;
        this.settledAt = now;
        this.updatedAt = now;
    }

    public void markQueuedOrSettled(LateEventAdjustmentStatus nextStatus, Instant now) {
        this.status = nextStatus;
        if (nextStatus == LateEventAdjustmentStatus.SETTLED) {
            this.settledAt = now;
        }
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionPeriodId() { return subscriptionPeriodId; }
    public UUID getOriginalInvoiceId() { return originalInvoiceId; }
    public UUID getOriginalPricingPlanVersionId() { return originalPricingPlanVersionId; }
    public UUID getOriginalPricingCalculationId() { return originalPricingCalculationId; }
    public UUID getResultingPricingCalculationId() { return resultingPricingCalculationId; }
    public String getAggregationRevisionSignature() { return aggregationRevisionSignature; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getOriginalSubtotal() { return originalSubtotal; }
    public BigDecimal getRecalculatedSubtotal() { return recalculatedSubtotal; }
    public BigDecimal getNetSubtotalDelta() { return netSubtotalDelta; }
    public BigDecimal getTaxDelta() { return taxDelta; }
    public BigDecimal getNetTotalDelta() { return netTotalDelta; }
    public LateEventAdjustmentDirection getAdjustmentDirection() { return adjustmentDirection; }
    public LateEventAdjustmentStatus getStatus() { return status; }
    public UUID getResultingCreditNoteId() { return resultingCreditNoteId; }
    public Map<String, Object> getEvidencePayload() { return evidencePayload; }
    public Instant getDetectedAt() { return detectedAt; }
    public Instant getSettledAt() { return settledAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
