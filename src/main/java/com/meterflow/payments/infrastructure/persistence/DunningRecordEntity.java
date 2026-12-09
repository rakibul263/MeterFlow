package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.DunningState;
import com.meterflow.shared.domain.CurrencyCode;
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

@Entity
@Table(name = "dunning_records")
public class DunningRecordEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "original_due_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal originalDueAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 25)
    private DunningState state;

    @Column(name = "current_step", nullable = false)
    private int currentStep;

    @Column(name = "initial_failed_at", nullable = false, updatable = false)
    private Instant initialFailedAt;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolution_reason", length = 500)
    private String resolutionReason;

    @Column(name = "last_failure_code", length = 80)
    private String lastFailureCode;

    @Column(name = "last_failure_reason", length = 500)
    private String lastFailureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DunningRecordEntity() {
    }

    public DunningRecordEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID invoiceId,
            UUID subscriptionId,
            UUID paymentId,
            CurrencyCode currency,
            BigDecimal originalDueAmount,
            Instant initialFailedAt,
            Instant nextRetryAt,
            String lastFailureCode,
            String lastFailureReason,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.invoiceId = invoiceId;
        this.subscriptionId = subscriptionId;
        this.paymentId = paymentId;
        this.currency = currency;
        this.originalDueAmount = originalDueAmount;
        this.state = DunningState.PAST_DUE;
        this.currentStep = 0;
        this.initialFailedAt = initialFailedAt;
        this.nextRetryAt = nextRetryAt;
        this.lastFailureCode = lastFailureCode;
        this.lastFailureReason = lastFailureReason;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getPaymentId() { return paymentId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getOriginalDueAmount() { return originalDueAmount; }
    public DunningState getState() { return state; }
    public int getCurrentStep() { return currentStep; }
    public Instant getInitialFailedAt() { return initialFailedAt; }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public Instant getSuspendedAt() { return suspendedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getResolutionReason() { return resolutionReason; }
    public String getLastFailureCode() { return lastFailureCode; }
    public String getLastFailureReason() { return lastFailureReason; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void markRetrying(int retryDayOffset, Instant now) {
        this.state = DunningState.RETRYING;
        this.currentStep = Math.max(this.currentStep, retryDayOffset);
        this.updatedAt = now;
    }

    public void recordRetryFailedAwaitingNext(
            Instant nextRetryAt,
            String failureCode,
            String failureReason,
            Instant now
    ) {
        this.state = DunningState.PAST_DUE;
        this.nextRetryAt = nextRetryAt;
        this.lastFailureCode = failureCode;
        this.lastFailureReason = failureReason;
        this.updatedAt = now;
    }

    public void recordFailureMetadataWhileOpen(
            UUID paymentId,
            String failureCode,
            String failureReason,
            Instant now
    ) {
        if (paymentId != null) {
            this.paymentId = paymentId;
        }
        this.lastFailureCode = failureCode;
        this.lastFailureReason = failureReason;
        this.updatedAt = now;
    }

    public void markSuspended(String failureCode, String failureReason, Instant now) {
        this.state = DunningState.SUSPENDED;
        this.nextRetryAt = null;
        this.suspendedAt = now;
        this.lastFailureCode = failureCode;
        this.lastFailureReason = failureReason;
        this.updatedAt = now;
    }

    public void markRecovered(UUID settlingPaymentId, String reason, Instant now) {
        this.state = DunningState.RECOVERED;
        if (settlingPaymentId != null) {
            this.paymentId = settlingPaymentId;
        }
        this.nextRetryAt = null;
        this.resolvedAt = now;
        this.resolutionReason = reason;
        this.updatedAt = now;
    }

    public void markWrittenOff(String reason, Instant now) {
        this.state = DunningState.WRITTEN_OFF;
        this.nextRetryAt = null;
        this.resolvedAt = now;
        this.resolutionReason = reason;
        this.updatedAt = now;
    }
}
