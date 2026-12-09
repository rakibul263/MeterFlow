package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.PaymentInitiationSource;
import com.meterflow.payments.api.PaymentStatus;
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
@Table(name = "payments")
public class PaymentEntity {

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

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private PaymentStatus status;

    @Column(name = "provider_name", nullable = false, length = 40)
    private String providerName;

    @Column(name = "provider_payment_ref", length = 120)
    private String providerPaymentRef;

    @Column(name = "payment_method_token_masked", length = 64)
    private String paymentMethodTokenMasked;

    @Enumerated(EnumType.STRING)
    @Column(name = "initiation_source", nullable = false, updatable = false, length = 30)
    private PaymentInitiationSource initiationSource;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "failure_code", length = 80)
    private String failureCode;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "initiated_at", nullable = false, updatable = false)
    private Instant initiatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentEntity() {
    }

    public PaymentEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID invoiceId,
            UUID subscriptionId,
            CurrencyCode currency,
            BigDecimal amount,
            String providerName,
            String paymentMethodTokenMasked,
            PaymentInitiationSource initiationSource,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.invoiceId = invoiceId;
        this.subscriptionId = subscriptionId;
        this.currency = currency;
        this.amount = amount;
        this.status = PaymentStatus.PENDING;
        this.providerName = providerName;
        this.paymentMethodTokenMasked = paymentMethodTokenMasked;
        this.initiationSource = initiationSource;
        this.idempotencyKey = idempotencyKey;
        this.attemptCount = 0;
        this.initiatedAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getAmount() { return amount; }
    public PaymentStatus getStatus() { return status; }
    public String getProviderName() { return providerName; }
    public String getProviderPaymentRef() { return providerPaymentRef; }
    public String getPaymentMethodTokenMasked() { return paymentMethodTokenMasked; }
    public PaymentInitiationSource getInitiationSource() { return initiationSource; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public int getAttemptCount() { return attemptCount; }
    public String getFailureCode() { return failureCode; }
    public String getFailureReason() { return failureReason; }
    public Instant getInitiatedAt() { return initiatedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public int startNextAttempt(BigDecimal currentChargeAmount, Instant now) {
        this.status = PaymentStatus.PROCESSING;
        if (currentChargeAmount != null && currentChargeAmount.compareTo(BigDecimal.ZERO) > 0) {
            this.amount = currentChargeAmount;
        }
        this.attemptCount += 1;
        this.updatedAt = now;
        return this.attemptCount;
    }

    public void markSucceeded(String providerPaymentRef, Instant now) {
        this.status = PaymentStatus.SUCCEEDED;
        this.providerPaymentRef = providerPaymentRef;
        this.failureCode = null;
        this.failureReason = null;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void markFailed(String failureCode, String failureReason, String providerPaymentRef, Instant now) {
        this.status = PaymentStatus.FAILED;
        this.failureCode = failureCode;
        this.failureReason = failureReason;
        if (providerPaymentRef != null) {
            this.providerPaymentRef = providerPaymentRef;
        }
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void markRequiresReview(String failureCode, String failureReason, String providerPaymentRef, Instant now) {
        this.status = PaymentStatus.REQUIRES_REVIEW;
        this.failureCode = failureCode;
        this.failureReason = failureReason;
        if (providerPaymentRef != null) {
            this.providerPaymentRef = providerPaymentRef;
        }
        this.updatedAt = now;
    }

    public void markCancelled(String reason, Instant now) {
        this.status = PaymentStatus.CANCELLED;
        this.failureCode = "PAYMENT_CANCELLED";
        this.failureReason = reason;
        this.completedAt = now;
        this.updatedAt = now;
    }
}
