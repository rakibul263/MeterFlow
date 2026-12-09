package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.InvoicePaymentStatus;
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
@Table(name = "invoice_payment_statuses")
public class InvoicePaymentStatusEntity {

    @Id
    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "invoice_grand_total", nullable = false, precision = 19, scale = 4)
    private BigDecimal invoiceGrandTotal;

    @Column(name = "net_payable_after_credits", nullable = false, precision = 19, scale = 4)
    private BigDecimal netPayableAfterCredits;

    @Column(name = "settled_paid_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal settledPaidAmount;

    @Column(name = "outstanding_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal outstandingAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 25)
    private InvoicePaymentStatus paymentStatus;

    @Column(name = "last_payment_id")
    private UUID lastPaymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_payment_status", length = 25)
    private PaymentStatus lastPaymentStatus;

    @Column(name = "due_date", nullable = false)
    private Instant dueDate;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected InvoicePaymentStatusEntity() {
    }

    public InvoicePaymentStatusEntity(
            UUID invoiceId,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            CurrencyCode currency,
            BigDecimal invoiceGrandTotal,
            BigDecimal netPayableAfterCredits,
            BigDecimal settledPaidAmount,
            BigDecimal outstandingAmount,
            InvoicePaymentStatus paymentStatus,
            Instant dueDate,
            Instant paidAt,
            Instant now
    ) {
        this.invoiceId = invoiceId;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.currency = currency;
        this.invoiceGrandTotal = invoiceGrandTotal;
        this.netPayableAfterCredits = netPayableAfterCredits;
        this.settledPaidAmount = settledPaidAmount;
        this.outstandingAmount = outstandingAmount;
        this.paymentStatus = paymentStatus;
        this.dueDate = dueDate;
        this.paidAt = paidAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getInvoiceId() { return invoiceId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getInvoiceGrandTotal() { return invoiceGrandTotal; }
    public BigDecimal getNetPayableAfterCredits() { return netPayableAfterCredits; }
    public BigDecimal getSettledPaidAmount() { return settledPaidAmount; }
    public BigDecimal getOutstandingAmount() { return outstandingAmount; }
    public InvoicePaymentStatus getPaymentStatus() { return paymentStatus; }
    public UUID getLastPaymentId() { return lastPaymentId; }
    public PaymentStatus getLastPaymentStatus() { return lastPaymentStatus; }
    public Instant getDueDate() { return dueDate; }
    public Instant getPaidAt() { return paidAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void applyRecomputedState(
            BigDecimal netPayableAfterCredits,
            BigDecimal settledPaidAmount,
            BigDecimal outstandingAmount,
            InvoicePaymentStatus paymentStatus,
            UUID lastPaymentId,
            PaymentStatus lastPaymentStatus,
            Instant paidAt,
            Instant now
    ) {
        this.netPayableAfterCredits = netPayableAfterCredits;
        this.settledPaidAmount = settledPaidAmount;
        this.outstandingAmount = outstandingAmount;
        this.paymentStatus = paymentStatus;
        if (lastPaymentId != null) {
            this.lastPaymentId = lastPaymentId;
        }
        if (lastPaymentStatus != null) {
            this.lastPaymentStatus = lastPaymentStatus;
        }
        this.paidAt = paidAt;
        this.updatedAt = now;
    }
}
