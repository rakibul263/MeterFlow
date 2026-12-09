package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.shared.domain.CurrencyCode;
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
 * JPA persistence entity for immutable-once-published plan versions in {@code pricing_plan_versions}.
 */
@Entity
@Table(name = "pricing_plan_versions")
public class PricingPlanVersionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "pricing_plan_id", nullable = false, updatable = false)
    private UUID pricingPlanId;

    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PricingPlanVersionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_cycle", nullable = false, length = 20)
    private BillingCycle billingCycle;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Column(name = "effective_from")
    private Instant effectiveFrom;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PricingPlanVersionEntity() {
    }

    public PricingPlanVersionEntity(
            UUID id,
            UUID organizationId,
            UUID pricingPlanId,
            int versionNumber,
            PricingPlanVersionStatus status,
            BillingCycle billingCycle,
            CurrencyCode currency,
            Instant effectiveFrom,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.pricingPlanId = pricingPlanId;
        this.versionNumber = versionNumber;
        this.status = status;
        this.billingCycle = billingCycle;
        this.currency = currency;
        this.effectiveFrom = effectiveFrom;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getPricingPlanId() { return pricingPlanId; }
    public int getVersionNumber() { return versionNumber; }
    public PricingPlanVersionStatus getStatus() { return status; }
    public BillingCycle getBillingCycle() { return billingCycle; }
    public CurrencyCode getCurrency() { return currency; }
    public Instant getEffectiveFrom() { return effectiveFrom; }
    public Instant getPublishedAt() { return publishedAt; }
    public Instant getArchivedAt() { return archivedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void updateDraft(BillingCycle billingCycle, Instant effectiveFrom, Instant updatedAt) {
        this.billingCycle = billingCycle;
        this.effectiveFrom = effectiveFrom;
        this.updatedAt = updatedAt;
    }

    public void markPublished(Instant effectiveFrom, Instant publishedAt) {
        this.status = PricingPlanVersionStatus.PUBLISHED;
        this.effectiveFrom = effectiveFrom != null ? effectiveFrom : publishedAt;
        this.publishedAt = publishedAt;
        this.updatedAt = publishedAt;
    }

    public void markArchived(Instant archivedAt) {
        this.status = PricingPlanVersionStatus.ARCHIVED;
        this.archivedAt = archivedAt;
        this.updatedAt = archivedAt;
    }
}
