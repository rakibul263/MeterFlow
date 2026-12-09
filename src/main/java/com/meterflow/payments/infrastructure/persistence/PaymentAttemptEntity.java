package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.PaymentAttemptStatus;
import com.meterflow.payments.api.PaymentAttemptTriggerSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "payment_attempts")
public class PaymentAttemptEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_source", nullable = false, updatable = false, length = 35)
    private PaymentAttemptTriggerSource triggerSource;

    @Column(name = "dunning_retry_id", updatable = false)
    private UUID dunningRetryId;

    @Column(name = "provider_name", nullable = false, updatable = false, length = 40)
    private String providerName;

    @Column(name = "provider_idempotency_key", nullable = false, updatable = false, length = 128)
    private String providerIdempotencyKey;

    @Column(name = "provider_reference", length = 120)
    private String providerReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private PaymentAttemptStatus status;

    @Column(name = "failure_code", length = 80)
    private String failureCode;

    @Column(name = "failure_description", length = 500)
    private String failureDescription;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "provider_metadata", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> providerMetadata;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Column(name = "initiated_at", nullable = false, updatable = false)
    private Instant initiatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected PaymentAttemptEntity() {
    }

    public PaymentAttemptEntity(
            UUID id,
            UUID paymentId,
            UUID organizationId,
            UUID invoiceId,
            int attemptNumber,
            PaymentAttemptTriggerSource triggerSource,
            UUID dunningRetryId,
            String providerName,
            String providerIdempotencyKey,
            Instant initiatedAt
    ) {
        this.id = id;
        this.paymentId = paymentId;
        this.organizationId = organizationId;
        this.invoiceId = invoiceId;
        this.attemptNumber = attemptNumber;
        this.triggerSource = triggerSource;
        this.dunningRetryId = dunningRetryId;
        this.providerName = providerName;
        this.providerIdempotencyKey = providerIdempotencyKey;
        this.status = PaymentAttemptStatus.INITIATED;
        this.providerMetadata = Map.of();
        this.initiatedAt = initiatedAt;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getInvoiceId() { return invoiceId; }
    public int getAttemptNumber() { return attemptNumber; }
    public PaymentAttemptTriggerSource getTriggerSource() { return triggerSource; }
    public UUID getDunningRetryId() { return dunningRetryId; }
    public String getProviderName() { return providerName; }
    public String getProviderIdempotencyKey() { return providerIdempotencyKey; }
    public String getProviderReference() { return providerReference; }
    public PaymentAttemptStatus getStatus() { return status; }
    public String getFailureCode() { return failureCode; }
    public String getFailureDescription() { return failureDescription; }
    public Map<String, Object> getProviderMetadata() { return providerMetadata; }
    public Integer getDurationMs() { return durationMs; }
    public Instant getInitiatedAt() { return initiatedAt; }
    public Instant getCompletedAt() { return completedAt; }

    public void markSucceeded(
            String providerReference,
            Map<String, Object> sanitizedMetadata,
            int durationMs,
            Instant completedAt
    ) {
        this.status = PaymentAttemptStatus.SUCCEEDED;
        this.providerReference = providerReference;
        this.failureCode = null;
        this.failureDescription = null;
        this.providerMetadata = sanitizedMetadata != null ? sanitizedMetadata : Map.of();
        this.durationMs = Math.max(0, durationMs);
        this.completedAt = completedAt;
    }

    public void markFailed(
            String providerReference,
            String failureCode,
            String failureDescription,
            Map<String, Object> sanitizedMetadata,
            int durationMs,
            Instant completedAt
    ) {
        this.status = PaymentAttemptStatus.FAILED;
        this.providerReference = providerReference;
        this.failureCode = failureCode;
        this.failureDescription = failureDescription;
        this.providerMetadata = sanitizedMetadata != null ? sanitizedMetadata : Map.of();
        this.durationMs = Math.max(0, durationMs);
        this.completedAt = completedAt;
    }

    public void markRequiresReview(
            String providerReference,
            String failureCode,
            String failureDescription,
            Map<String, Object> sanitizedMetadata,
            int durationMs,
            Instant completedAt
    ) {
        this.status = PaymentAttemptStatus.REQUIRES_REVIEW;
        this.providerReference = providerReference;
        this.failureCode = failureCode;
        this.failureDescription = failureDescription;
        this.providerMetadata = sanitizedMetadata != null ? sanitizedMetadata : Map.of();
        this.durationMs = Math.max(0, durationMs);
        this.completedAt = completedAt;
    }
}
