package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.credits.api.CreditNoteSettlementType;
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

/**
 * Concurrency-locked invoice credit & correction summary enforcing storage-level
 * over-crediting and over-application CHECK limits without mutating {@code invoices}.
 */
@Entity
@Table(name = "invoice_credit_summaries")
public class InvoiceCreditSummaryEntity {

    @Id
    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "invoice_subtotal", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal invoiceSubtotal;

    @Column(name = "invoice_tax_total", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal invoiceTaxTotal;

    @Column(name = "invoice_grand_total", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal invoiceGrandTotal;

    @Column(name = "applied_credit_total", nullable = false, precision = 19, scale = 4)
    private BigDecimal appliedCreditTotal;

    @Column(name = "credit_note_subtotal", nullable = false, precision = 19, scale = 4)
    private BigDecimal creditNoteSubtotal;

    @Column(name = "credit_note_tax", nullable = false, precision = 19, scale = 4)
    private BigDecimal creditNoteTax;

    @Column(name = "credit_note_total", nullable = false, precision = 19, scale = 4)
    private BigDecimal creditNoteTotal;

    @Column(name = "receivable_reduction_cn_total", nullable = false, precision = 19, scale = 4)
    private BigDecimal receivableReductionCnTotal;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected InvoiceCreditSummaryEntity() {
    }

    public BigDecimal remainingOutstandingAmount() {
        BigDecimal rem = invoiceGrandTotal.subtract(receivableReductionCnTotal).subtract(appliedCreditTotal);
        return rem.max(BigDecimal.ZERO.setScale(currency.minorUnitScale()));
    }

    public void addCreditApplication(BigDecimal amount, Instant now) {
        this.appliedCreditTotal = this.appliedCreditTotal.add(amount);
        this.updatedAt = now;
    }

    public void reverseCreditApplication(BigDecimal amount, Instant now) {
        this.appliedCreditTotal = this.appliedCreditTotal.subtract(amount);
        this.updatedAt = now;
    }

    public void applyFinalizedCreditNote(
            BigDecimal subtotal,
            BigDecimal tax,
            BigDecimal total,
            CreditNoteSettlementType settlementType,
            Instant now
    ) {
        this.creditNoteSubtotal = this.creditNoteSubtotal.add(subtotal);
        this.creditNoteTax = this.creditNoteTax.add(tax);
        this.creditNoteTotal = this.creditNoteTotal.add(total);
        if (settlementType == CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE) {
            this.receivableReductionCnTotal = this.receivableReductionCnTotal.add(total);
        }
        this.updatedAt = now;
    }

    public void reverseFinalizedCreditNote(
            BigDecimal subtotal,
            BigDecimal tax,
            BigDecimal total,
            CreditNoteSettlementType settlementType,
            Instant now
    ) {
        this.creditNoteSubtotal = this.creditNoteSubtotal.subtract(subtotal);
        this.creditNoteTax = this.creditNoteTax.subtract(tax);
        this.creditNoteTotal = this.creditNoteTotal.subtract(total);
        if (settlementType == CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE) {
            this.receivableReductionCnTotal = this.receivableReductionCnTotal.subtract(total);
        }
        this.updatedAt = now;
    }

    public UUID getInvoiceId() { return invoiceId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getInvoiceSubtotal() { return invoiceSubtotal; }
    public BigDecimal getInvoiceTaxTotal() { return invoiceTaxTotal; }
    public BigDecimal getInvoiceGrandTotal() { return invoiceGrandTotal; }
    public BigDecimal getAppliedCreditTotal() { return appliedCreditTotal; }
    public BigDecimal getCreditNoteSubtotal() { return creditNoteSubtotal; }
    public BigDecimal getCreditNoteTax() { return creditNoteTax; }
    public BigDecimal getCreditNoteTotal() { return creditNoteTotal; }
    public BigDecimal getReceivableReductionCnTotal() { return receivableReductionCnTotal; }
    public long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }
}
