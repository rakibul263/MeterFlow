package com.meterflow.subscription.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Optional reusable trial rules mapped to a pricing plan version in {@code trial_configurations}.
 */
@Entity
@Table(name = "trial_configurations")
public class TrialConfigurationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "pricing_plan_version_id", nullable = false, updatable = false)
    private UUID pricingPlanVersionId;

    @Column(name = "trial_days", nullable = false)
    private int trialDays;

    @Column(name = "auto_convert_to_paid", nullable = false)
    private boolean autoConvertToPaid;

    @Column(name = "usage_included_during_trial", nullable = false)
    private boolean usageIncludedDuringTrial;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TrialConfigurationEntity() {
    }

    public TrialConfigurationEntity(
            UUID id,
            UUID organizationId,
            UUID pricingPlanVersionId,
            int trialDays,
            boolean autoConvertToPaid,
            boolean usageIncludedDuringTrial,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.trialDays = trialDays;
        this.autoConvertToPaid = autoConvertToPaid;
        this.usageIncludedDuringTrial = usageIncludedDuringTrial;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public int getTrialDays() { return trialDays; }
    public boolean isAutoConvertToPaid() { return autoConvertToPaid; }
    public boolean isUsageIncludedDuringTrial() { return usageIncludedDuringTrial; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void update(int trialDays, boolean autoConvertToPaid, boolean usageIncludedDuringTrial, Instant updatedAt) {
        this.trialDays = trialDays;
        this.autoConvertToPaid = autoConvertToPaid;
        this.usageIncludedDuringTrial = usageIncludedDuringTrial;
        this.updatedAt = updatedAt;
    }
}
