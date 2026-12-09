package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.InvoiceStatus;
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

/**
 * Authoritative persisted invoice aggregate in {@code invoices}.
 * Finalized instances are strictly immutable via both domain checks and PostgreSQL trigger guards.
 */
@Entity
@Table(name = "invoices")
public class InvoiceEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "invoice_number", length = 64)
    private String invoiceNumber;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "subscription_period_id", nullable = false, updatable = false)
    private UUID subscriptionPeriodId;

    @Column(name = "billing_run_id")
    private UUID billingRunId;

    @Column(name = "pricing_plan_id", nullable = false)
    private UUID pricingPlanId;

    @Column(name = "pricing_plan_version_id", nullable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "pricing_calculation_id")
    private UUID pricingCalculationId;

    @Column(name = "invoice_type", nullable = false, length = 20, updatable = false)
    private String invoiceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private InvoiceStatus status;

    @Column(name = "billing_period_start", nullable = false, updatable = false)
    private Instant billingPeriodStart;

    @Column(name = "billing_period_end", nullable = false, updatable = false)
    private Instant billingPeriodEnd;

    @Column(name = "issue_date")
    private Instant issueDate;

    @Column(name = "due_date")
    private Instant dueDate;

    @Column(name = "subtotal_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal subtotalAmount;

    @Column(name = "discount_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal discountTotalAmount;

    @Column(name = "tax_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal taxTotalAmount;

    @Column(name = "grand_total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal grandTotalAmount;

    @Column(name = "rounding_mode", nullable = false, length = 20)
    private String roundingMode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calculation_trace", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> calculationTrace;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "void_reason", length = 500)
    private String voidReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected InvoiceEntity() {
    }

    public InvoiceEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID subscriptionPeriodId,
            UUID billingRunId,
            UUID pricingPlanId,
            UUID pricingPlanVersionId,
            UUID pricingCalculationId,
            CurrencyCode currency,
            Instant billingPeriodStart,
            Instant billingPeriodEnd,
            BigDecimal subtotalAmount,
            BigDecimal discountTotalAmount,
            BigDecimal taxTotalAmount,
            BigDecimal grandTotalAmount,
            String roundingMode,
            Map<String, Object> calculationTrace,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.subscriptionPeriodId = subscriptionPeriodId;
        this.billingRunId = billingRunId;
        this.pricingPlanId = pricingPlanId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.pricingCalculationId = pricingCalculationId;
        this.invoiceType = "PERIODIC";
        this.currency = currency;
        this.status = InvoiceStatus.DRAFT;
        this.billingPeriodStart = billingPeriodStart;
        this.billingPeriodEnd = billingPeriodEnd;
        this.subtotalAmount = subtotalAmount;
        this.discountTotalAmount = discountTotalAmount;
        this.taxTotalAmount = taxTotalAmount;
        this.grandTotalAmount = grandTotalAmount;
        this.roundingMode = roundingMode;
        this.calculationTrace = calculationTrace == null ? Map.of() : calculationTrace;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void recalculateDraft(
            UUID billingRunId,
            UUID pricingPlanVersionId,
            UUID pricingCalculationId,
            BigDecimal subtotalAmount,
            BigDecimal discountTotalAmount,
            BigDecimal taxTotalAmount,
            BigDecimal grandTotalAmount,
            Map<String, Object> calculationTrace,
            Instant now
    ) {
        this.billingRunId = billingRunId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.pricingCalculationId = pricingCalculationId;
        this.subtotalAmount = subtotalAmount;
        this.discountTotalAmount = discountTotalAmount;
        this.taxTotalAmount = taxTotalAmount;
        this.grandTotalAmount = grandTotalAmount;
        this.calculationTrace = calculationTrace == null ? Map.of() : calculationTrace;
        this.updatedAt = now;
    }

    public void finalizeInvoice(String invoiceNumber, Instant issueDate, Instant dueDate, Instant finalizedAt) {
        this.invoiceNumber = invoiceNumber;
        this.status = InvoiceStatus.FINALIZED;
        this.issueDate = issueDate;
        this.dueDate = dueDate;
        this.finalizedAt = finalizedAt;
        this.updatedAt = finalizedAt;
    }

    public UUID getId() { return id; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getSubscriptionPeriodId() { return subscriptionPeriodId; }
    public UUID getBillingRunId() { return billingRunId; }
    public UUID getPricingPlanId() { return pricingPlanId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public UUID getPricingCalculationId() { return pricingCalculationId; }
    public String getInvoiceType() { return invoiceType; }
    public CurrencyCode getCurrency() { return currency; }
    public InvoiceStatus getStatus() { return status; }
    public Instant getBillingPeriodStart() { return billingPeriodStart; }
    public Instant getBillingPeriodEnd() { return billingPeriodEnd; }
    public Instant getIssueDate() { return issueDate; }
    public Instant getDueDate() { return dueDate; }
    public BigDecimal getSubtotalAmount() { return subtotalAmount; }
    public BigDecimal getDiscountTotalAmount() { return discountTotalAmount; }
    public BigDecimal getTaxTotalAmount() { return taxTotalAmount; }
    public BigDecimal getGrandTotalAmount() { return grandTotalAmount; }
    public String getRoundingMode() { return roundingMode; }
    public Map<String, Object> getCalculationTrace() { return calculationTrace; }
    public Instant getFinalizedAt() { return finalizedAt; }
    public Instant getVoidedAt() { return voidedAt; }
    public String getVoidReason() { return voidReason; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
