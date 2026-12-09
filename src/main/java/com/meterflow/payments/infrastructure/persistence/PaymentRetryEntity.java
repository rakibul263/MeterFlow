package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.PaymentRetryStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_retries")
public class PaymentRetryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "dunning_record_id", nullable = false, updatable = false)
    private UUID dunningRecordId;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "retry_day_offset", nullable = false, updatable = false)
    private int retryDayOffset;

    @Column(name = "scheduled_at", nullable = false, updatable = false)
    private Instant scheduledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private PaymentRetryStatus status;

    @Column(name = "claimed_at")
    private Instant claimedAt;

    @Column(name = "executed_at")
    private Instant executedAt;

    @Column(name = "attempt_id")
    private UUID attemptId;

    @Column(name = "failure_code", length = 80)
    private String failureCode;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentRetryEntity() {
    }

    public PaymentRetryEntity(
            UUID id,
            UUID organizationId,
            UUID dunningRecordId,
            UUID paymentId,
            UUID invoiceId,
            int retryDayOffset,
            Instant scheduledAt,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.dunningRecordId = dunningRecordId;
        this.paymentId = paymentId;
        this.invoiceId = invoiceId;
        this.retryDayOffset = retryDayOffset;
        this.scheduledAt = scheduledAt;
        this.status = PaymentRetryStatus.SCHEDULED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getDunningRecordId() { return dunningRecordId; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getInvoiceId() { return invoiceId; }
    public int getRetryDayOffset() { return retryDayOffset; }
    public Instant getScheduledAt() { return scheduledAt; }
    public PaymentRetryStatus getStatus() { return status; }
    public Instant getClaimedAt() { return claimedAt; }
    public Instant getExecutedAt() { return executedAt; }
    public UUID getAttemptId() { return attemptId; }
    public String getFailureCode() { return failureCode; }
    public String getFailureReason() { return failureReason; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void markClaimed(Instant now) {
        this.status = PaymentRetryStatus.CLAIMED;
        this.claimedAt = now;
        this.updatedAt = now;
    }

    public void markExecuted(UUID attemptId, String failureCode, String failureReason, Instant now) {
        this.status = PaymentRetryStatus.EXECUTED;
        this.attemptId = attemptId;
        this.failureCode = failureCode;
        this.failureReason = failureReason;
        this.executedAt = now;
        this.updatedAt = now;
    }

    public void markCancelled(String reason, Instant now) {
        this.status = PaymentRetryStatus.CANCELLED;
        this.failureCode = "CANCELLED";
        this.failureReason = reason;
        this.updatedAt = now;
    }

    public void markSkipped(String reason, Instant now) {
        this.status = PaymentRetryStatus.SKIPPED;
        this.failureCode = "SKIPPED";
        this.failureReason = reason;
        this.updatedAt = now;
    }
}
