package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.subscription.api.SubscriptionPeriodStatus;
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
 * Authoritative subscription billing window persisted in {@code subscription_periods}.
 */
@Entity
@Table(name = "subscription_periods")
public class SubscriptionPeriodEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "subscription_id", nullable = false, updatable = false)
    private UUID subscriptionId;

    @Column(name = "pricing_plan_version_id", nullable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "period_index", nullable = false, updatable = false)
    private int periodIndex;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "grace_ends_at", nullable = false, updatable = false)
    private Instant graceEndsAt;

    @Column(name = "is_trial", nullable = false, updatable = false)
    private boolean trial;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private SubscriptionPeriodStatus status;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SubscriptionPeriodEntity() {
    }

    public SubscriptionPeriodEntity(
            UUID id,
            UUID organizationId,
            UUID subscriptionId,
            UUID pricingPlanVersionId,
            int periodIndex,
            Instant periodStart,
            Instant periodEnd,
            Instant graceEndsAt,
            boolean trial,
            SubscriptionPeriodStatus status,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.subscriptionId = subscriptionId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.periodIndex = periodIndex;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.graceEndsAt = graceEndsAt;
        this.trial = trial;
        this.status = status;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public int getPeriodIndex() { return periodIndex; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public Instant getGraceEndsAt() { return graceEndsAt; }
    public boolean isTrial() { return trial; }
    public SubscriptionPeriodStatus getStatus() { return status; }
    public Instant getClosedAt() { return closedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }

    public void updatePlanVersion(UUID newPlanVersionId) {
        this.pricingPlanVersionId = newPlanVersionId;
    }

    public void closeInGrace(Instant closedAt) {
        this.status = SubscriptionPeriodStatus.CLOSED_IN_GRACE;
        this.closedAt = closedAt;
    }
}
