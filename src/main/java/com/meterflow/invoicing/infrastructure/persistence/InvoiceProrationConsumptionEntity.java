package com.meterflow.invoicing.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Uniqueness guard in {@code invoice_proration_consumptions} ensuring a Phase 6
 * proration adjustment is attached to at most one invoice.
 */
@Entity
@Table(name = "invoice_proration_consumptions")
public class InvoiceProrationConsumptionEntity {

    @Id
    @Column(name = "proration_adjustment_id", nullable = false, updatable = false)
    private UUID prorationAdjustmentId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "consumed_at", nullable = false, updatable = false)
    private Instant consumedAt;

    protected InvoiceProrationConsumptionEntity() {
    }

    public InvoiceProrationConsumptionEntity(
            UUID prorationAdjustmentId,
            UUID organizationId,
            UUID invoiceId,
            UUID subscriptionId,
            Instant consumedAt
    ) {
        this.prorationAdjustmentId = prorationAdjustmentId;
        this.organizationId = organizationId;
        this.invoiceId = invoiceId;
        this.subscriptionId = subscriptionId;
        this.consumedAt = consumedAt;
    }

    public UUID getProrationAdjustmentId() { return prorationAdjustmentId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public Instant getConsumedAt() { return consumedAt; }
}
