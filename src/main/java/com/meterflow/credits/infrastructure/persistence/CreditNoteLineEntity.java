package com.meterflow.credits.infrastructure.persistence;

import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "credit_note_lines")
public class CreditNoteLineEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "credit_note_id", nullable = false, updatable = false)
    private UUID creditNoteId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "line_number", nullable = false, updatable = false)
    private int lineNumber;

    @Column(name = "original_invoice_line_id", updatable = false)
    private UUID originalInvoiceLineId;

    @Column(name = "description", nullable = false, updatable = false, length = 300)
    private String description;

    @Column(name = "quantity", updatable = false, precision = 24, scale = 6)
    private BigDecimal quantity;

    @Column(name = "subtotal_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal subtotalAmount;

    @Column(name = "tax_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal taxAmount;

    @Column(name = "total_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "tax_rule_id", updatable = false)
    private UUID taxRuleId;

    @Column(name = "tax_rate_snapshot", updatable = false, precision = 7, scale = 4)
    private BigDecimal taxRateSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calculation_metadata", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> calculationMetadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CreditNoteLineEntity() {
    }

    public CreditNoteLineEntity(
            UUID id,
            UUID creditNoteId,
            UUID organizationId,
            int lineNumber,
            UUID originalInvoiceLineId,
            String description,
            BigDecimal quantity,
            BigDecimal subtotalAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            UUID taxRuleId,
            BigDecimal taxRateSnapshot,
            CurrencyCode currency,
            Map<String, Object> calculationMetadata,
            Instant createdAt
    ) {
        this.id = id;
        this.creditNoteId = creditNoteId;
        this.organizationId = organizationId;
        this.lineNumber = lineNumber;
        this.originalInvoiceLineId = originalInvoiceLineId;
        this.description = description;
        this.quantity = quantity;
        this.subtotalAmount = subtotalAmount;
        this.taxAmount = taxAmount;
        this.totalAmount = totalAmount;
        this.taxRuleId = taxRuleId;
        this.taxRateSnapshot = taxRateSnapshot;
        this.currency = currency;
        this.calculationMetadata = calculationMetadata == null ? Map.of() : calculationMetadata;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getCreditNoteId() { return creditNoteId; }
    public UUID getOrganizationId() { return organizationId; }
    public int getLineNumber() { return lineNumber; }
    public UUID getOriginalInvoiceLineId() { return originalInvoiceLineId; }
    public String getDescription() { return description; }
    public BigDecimal getQuantity() { return quantity; }
    public BigDecimal getSubtotalAmount() { return subtotalAmount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public UUID getTaxRuleId() { return taxRuleId; }
    public BigDecimal getTaxRateSnapshot() { return taxRateSnapshot; }
    public CurrencyCode getCurrency() { return currency; }
    public Map<String, Object> getCalculationMetadata() { return calculationMetadata; }
    public Instant getCreatedAt() { return createdAt; }
}
