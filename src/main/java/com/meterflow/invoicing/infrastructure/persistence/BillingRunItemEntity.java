package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.BillingRunItemStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * Staged partitioned subscription period unit of work persisted in {@code billing_run_items}.
 */
@Entity
@Table(name = "billing_run_items")
public class BillingRunItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "billing_run_id", nullable = false, updatable = false)
    private UUID billingRunId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "subscription_period_id", nullable = false, updatable = false)
    private UUID subscriptionPeriodId;

    @Column(name = "pricing_plan_version_id", nullable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "partition_id", nullable = false)
    private int partitionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private BillingRunItemStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "invoice_id")
    private UUID invoiceId;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BillingRunItemEntity() {
    }

    public BillingRunItemEntity(
            UUID id,
            UUID billingRunId,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID pricingPlanVersionId,
            Instant periodStart,
            Instant periodEnd,
            int partitionId,
            Instant now
    ) {
        this.id = id;
        this.billingRunId = billingRunId;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.subscriptionPeriodId = subscriptionPeriodId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.partitionId = partitionId;
        this.status = BillingRunItemStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markSucceeded(UUID invoiceId, Instant now) {
        this.status = BillingRunItemStatus.SUCCEEDED;
        this.attemptCount++;
        this.invoiceId = invoiceId;
        this.errorCode = null;
        this.errorMessage = null;
        this.processedAt = now;
        this.updatedAt = now;
    }

    public void markFailed(String errorCode, String errorMessage, Instant now) {
        this.status = BillingRunItemStatus.FAILED;
        this.attemptCount++;
        this.errorCode = errorCode != null && errorCode.length() > 64 ? errorCode.substring(0, 64) : errorCode;
        this.errorMessage = errorMessage != null && errorMessage.length() > 500 ? errorMessage.substring(0, 500) : errorMessage;
        this.processedAt = now;
        this.updatedAt = now;
    }

    public void resetForRetry(Instant now) {
        this.status = BillingRunItemStatus.PENDING;
        this.errorCode = null;
        this.errorMessage = null;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getBillingRunId() { return billingRunId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionPeriodId() { return subscriptionPeriodId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public int getPartitionId() { return partitionId; }
    public BillingRunItemStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public UUID getInvoiceId() { return invoiceId; }
    public String getErrorCode() { return errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getProcessedAt() { return processedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
