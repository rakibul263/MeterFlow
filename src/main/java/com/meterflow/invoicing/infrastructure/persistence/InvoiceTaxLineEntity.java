package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Immutable historical tax snapshot stored in {@code invoice_tax_lines}.
 */
@Entity
@Table(name = "invoice_tax_lines")
public class InvoiceTaxLineEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "tax_rule_id", nullable = false, updatable = false)
    private UUID taxRuleId;

    @Column(name = "tax_rule_code_snapshot", nullable = false, length = 64, updatable = false)
    private String taxRuleCodeSnapshot;

    @Column(name = "tax_name_snapshot", nullable = false, length = 150, updatable = false)
    private String taxNameSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_type_snapshot", nullable = false, length = 30, updatable = false)
    private TaxType taxTypeSnapshot;

    @Column(name = "rate_percent_snapshot", nullable = false, precision = 7, scale = 4, updatable = false)
    private BigDecimal ratePercentSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_mode_snapshot", nullable = false, length = 20, updatable = false)
    private TaxCalculationMode calculationModeSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "applicable_category", nullable = false, length = 30, updatable = false)
    private TaxCategoryScope applicableCategory;

    @Column(name = "taxable_basis_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal taxableBasisAmount;

    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal taxAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Column(name = "effective_at_used", nullable = false, updatable = false)
    private Instant effectiveAtUsed;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected InvoiceTaxLineEntity() {
    }

    public InvoiceTaxLineEntity(
            UUID id,
            UUID invoiceId,
            UUID organizationId,
            UUID taxRuleId,
            String taxRuleCodeSnapshot,
            String taxNameSnapshot,
            TaxType taxTypeSnapshot,
            BigDecimal ratePercentSnapshot,
            TaxCalculationMode calculationModeSnapshot,
            TaxCategoryScope applicableCategory,
            BigDecimal taxableBasisAmount,
            BigDecimal taxAmount,
            CurrencyCode currency,
            Instant effectiveAtUsed,
            Instant createdAt
    ) {
        this.id = id;
        this.invoiceId = invoiceId;
        this.organizationId = organizationId;
        this.taxRuleId = taxRuleId;
        this.taxRuleCodeSnapshot = taxRuleCodeSnapshot;
        this.taxNameSnapshot = taxNameSnapshot;
        this.taxTypeSnapshot = taxTypeSnapshot;
        this.ratePercentSnapshot = ratePercentSnapshot;
        this.calculationModeSnapshot = calculationModeSnapshot;
        this.applicableCategory = applicableCategory;
        this.taxableBasisAmount = taxableBasisAmount;
        this.taxAmount = taxAmount;
        this.currency = currency;
        this.effectiveAtUsed = effectiveAtUsed;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getTaxRuleId() { return taxRuleId; }
    public String getTaxRuleCodeSnapshot() { return taxRuleCodeSnapshot; }
    public String getTaxNameSnapshot() { return taxNameSnapshot; }
    public TaxType getTaxTypeSnapshot() { return taxTypeSnapshot; }
    public BigDecimal getRatePercentSnapshot() { return ratePercentSnapshot; }
    public TaxCalculationMode getCalculationModeSnapshot() { return calculationModeSnapshot; }
    public TaxCategoryScope getApplicableCategory() { return applicableCategory; }
    public BigDecimal getTaxableBasisAmount() { return taxableBasisAmount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public Instant getEffectiveAtUsed() { return effectiveAtUsed; }
    public Instant getCreatedAt() { return createdAt; }
}
