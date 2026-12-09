package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.BillingRunStatus;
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
 * Persisted Spring Batch billing run header in {@code billing_runs}.
 */
@Entity
@Table(name = "billing_runs")
public class BillingRunEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "billing_period_start")
    private Instant billingPeriodStart;

    @Column(name = "billing_period_end")
    private Instant billingPeriodEnd;

    @Column(name = "cutoff_timestamp", nullable = false, updatable = false)
    private Instant cutoffTimestamp;

    @Column(name = "target_customer_id")
    private UUID targetCustomerId;

    @Column(name = "target_subscription_id")
    private UUID targetSubscriptionId;

    @Column(name = "auto_finalize", nullable = false)
    private boolean autoFinalize;

    @Column(name = "spring_batch_job_exec_id")
    private Long springBatchJobExecutionId;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BillingRunStatus status;

    @Column(name = "total_eligible", nullable = false)
    private int totalEligible;

    @Column(name = "processed_count", nullable = false)
    private int processedCount;

    @Column(name = "succeeded_count", nullable = false)
    private int succeededCount;

    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    @Column(name = "draft_invoices_created", nullable = false)
    private int draftInvoicesCreated;

    @Column(name = "finalized_invoices_created", nullable = false)
    private int finalizedInvoicesCreated;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "requested_by", length = 120)
    private String requestedBy;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BillingRunEntity() {
    }

    public BillingRunEntity(
            UUID id,
            UUID organizationId,
            Instant billingPeriodStart,
            Instant billingPeriodEnd,
            Instant cutoffTimestamp,
            UUID targetCustomerId,
            UUID targetSubscriptionId,
            boolean autoFinalize,
            String idempotencyKey,
            String requestedBy,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.billingPeriodStart = billingPeriodStart;
        this.billingPeriodEnd = billingPeriodEnd;
        this.cutoffTimestamp = cutoffTimestamp;
        this.targetCustomerId = targetCustomerId;
        this.targetSubscriptionId = targetSubscriptionId;
        this.autoFinalize = autoFinalize;
        this.idempotencyKey = idempotencyKey;
        this.status = BillingRunStatus.CREATED;
        this.requestedBy = requestedBy;
        this.scheduledAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markRunning(Long batchJobExecId, Instant now) {
        this.status = BillingRunStatus.RUNNING;
        if (batchJobExecId != null) {
            this.springBatchJobExecutionId = batchJobExecId;
        }
        if (this.startedAt == null) {
            this.startedAt = now;
        }
        this.updatedAt = now;
    }

    public void updateTotalEligible(int totalEligible, Instant now) {
        this.totalEligible = totalEligible;
        this.updatedAt = now;
    }

    public void recordCompletion(
            BillingRunStatus finalStatus,
            int totalEligible,
            int succeededCount,
            int failedCount,
            int draftInvoicesCreated,
            int finalizedInvoicesCreated,
            String errorSummary,
            Instant now
    ) {
        this.status = finalStatus;
        this.totalEligible = totalEligible;
        this.processedCount = succeededCount + failedCount;
        this.succeededCount = succeededCount;
        this.failedCount = failedCount;
        this.draftInvoicesCreated = draftInvoicesCreated;
        this.finalizedInvoicesCreated = finalizedInvoicesCreated;
        this.errorSummary = errorSummary;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void attachBatchExecutionId(Long batchExecId, Instant now) {
        this.springBatchJobExecutionId = batchExecId;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public Instant getBillingPeriodStart() { return billingPeriodStart; }
    public Instant getBillingPeriodEnd() { return billingPeriodEnd; }
    public Instant getCutoffTimestamp() { return cutoffTimestamp; }
    public UUID getTargetCustomerId() { return targetCustomerId; }
    public UUID getTargetSubscriptionId() { return targetSubscriptionId; }
    public boolean isAutoFinalize() { return autoFinalize; }
    public Long getSpringBatchJobExecutionId() { return springBatchJobExecutionId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public BillingRunStatus getStatus() { return status; }
    public int getTotalEligible() { return totalEligible; }
    public int getProcessedCount() { return processedCount; }
    public int getSucceededCount() { return succeededCount; }
    public int getFailedCount() { return failedCount; }
    public int getDraftInvoicesCreated() { return draftInvoicesCreated; }
    public int getFinalizedInvoicesCreated() { return finalizedInvoicesCreated; }
    public String getErrorSummary() { return errorSummary; }
    public String getRequestedBy() { return requestedBy; }
    public Instant getScheduledAt() { return scheduledAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
