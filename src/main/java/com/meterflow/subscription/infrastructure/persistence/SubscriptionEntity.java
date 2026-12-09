package com.meterflow.subscription.infrastructure.persistence;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.SubscriptionStatus;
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
 * Authoritative persisted subscription aggregate in {@code subscriptions}.
 */
@Entity
@Table(name = "subscriptions")
public class SubscriptionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "pricing_plan_id", nullable = false)
    private UUID pricingPlanId;

    @Column(name = "pricing_plan_version_id", nullable = false)
    private UUID pricingPlanVersionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_cycle", nullable = false, length = 20)
    private BillingCycle billingCycle;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SubscriptionStatus status;

    @Column(name = "seat_count", nullable = false)
    private int seatCount;

    @Column(name = "usage_eligible", nullable = false)
    private boolean usageEligible;

    @Column(name = "anchor_day", nullable = false)
    private int anchorDay;

    @Column(name = "anchor_timestamp", nullable = false)
    private Instant anchorTimestamp;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "current_period_start")
    private Instant currentPeriodStart;

    @Column(name = "current_period_end")
    private Instant currentPeriodEnd;

    @Column(name = "next_renewal_at")
    private Instant nextRenewalAt;

    @Column(name = "trial_start")
    private Instant trialStart;

    @Column(name = "trial_end")
    private Instant trialEnd;

    @Column(name = "trial_auto_convert", nullable = false)
    private boolean trialAutoConvert;

    @Column(name = "trial_usage_included", nullable = false)
    private boolean trialUsageIncluded;

    @Column(name = "cancel_at_period_end", nullable = false)
    private boolean cancelAtPeriodEnd;

    @Column(name = "cancellation_requested_at")
    private Instant cancellationRequestedAt;

    @Column(name = "cancellation_effective_at")
    private Instant cancellationEffectiveAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @Column(name = "paused_at")
    private Instant pausedAt;

    @Column(name = "resumed_at")
    private Instant resumedAt;

    @Column(name = "pause_reason", length = 500)
    private String pauseReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SubscriptionEntity() {
    }

    public SubscriptionEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID pricingPlanId,
            UUID pricingPlanVersionId,
            CurrencyCode currency,
            BillingCycle billingCycle,
            SubscriptionStatus status,
            int seatCount,
            boolean usageEligible,
            int anchorDay,
            Instant anchorTimestamp,
            Instant startedAt,
            Instant currentPeriodStart,
            Instant currentPeriodEnd,
            Instant nextRenewalAt,
            Instant trialStart,
            Instant trialEnd,
            boolean trialAutoConvert,
            boolean trialUsageIncluded,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.pricingPlanId = pricingPlanId;
        this.pricingPlanVersionId = pricingPlanVersionId;
        this.currency = currency;
        this.billingCycle = billingCycle;
        this.status = status;
        this.seatCount = seatCount;
        this.usageEligible = usageEligible;
        this.anchorDay = anchorDay;
        this.anchorTimestamp = anchorTimestamp;
        this.startedAt = startedAt;
        this.currentPeriodStart = currentPeriodStart;
        this.currentPeriodEnd = currentPeriodEnd;
        this.nextRenewalAt = nextRenewalAt;
        this.trialStart = trialStart;
        this.trialEnd = trialEnd;
        this.trialAutoConvert = trialAutoConvert;
        this.trialUsageIncluded = trialUsageIncluded;
        this.cancelAtPeriodEnd = false;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getPricingPlanId() { return pricingPlanId; }
    public UUID getPricingPlanVersionId() { return pricingPlanVersionId; }
    public CurrencyCode getCurrency() { return currency; }
    public BillingCycle getBillingCycle() { return billingCycle; }
    public SubscriptionStatus getStatus() { return status; }
    public int getSeatCount() { return seatCount; }
    public boolean isUsageEligible() { return usageEligible; }
    public int getAnchorDay() { return anchorDay; }
    public Instant getAnchorTimestamp() { return anchorTimestamp; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCurrentPeriodStart() { return currentPeriodStart; }
    public Instant getCurrentPeriodEnd() { return currentPeriodEnd; }
    public Instant getNextRenewalAt() { return nextRenewalAt; }
    public Instant getTrialStart() { return trialStart; }
    public Instant getTrialEnd() { return trialEnd; }
    public boolean isTrialAutoConvert() { return trialAutoConvert; }
    public boolean isTrialUsageIncluded() { return trialUsageIncluded; }
    public boolean isCancelAtPeriodEnd() { return cancelAtPeriodEnd; }
    public Instant getCancellationRequestedAt() { return cancellationRequestedAt; }
    public Instant getCancellationEffectiveAt() { return cancellationEffectiveAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public String getCancellationReason() { return cancellationReason; }
    public Instant getPausedAt() { return pausedAt; }
    public Instant getResumedAt() { return resumedAt; }
    public String getPauseReason() { return pauseReason; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void activateFromPending(Instant periodStart, Instant periodEnd, int anchorDay, Instant anchorTimestamp, Instant now) {
        this.status = SubscriptionStatus.ACTIVE;
        this.usageEligible = true;
        this.anchorDay = anchorDay;
        this.anchorTimestamp = anchorTimestamp;
        this.currentPeriodStart = periodStart;
        this.currentPeriodEnd = periodEnd;
        this.nextRenewalAt = periodEnd;
        this.updatedAt = now;
    }

    public void startTrialFromPending(Instant trialStart, Instant trialEnd, int trialDays, boolean autoConvert, boolean usageIncluded, Instant now) {
        this.status = SubscriptionStatus.TRIALING;
        this.trialStart = trialStart;
        this.trialEnd = trialEnd;
        this.trialAutoConvert = autoConvert;
        this.trialUsageIncluded = usageIncluded;
        this.usageEligible = usageIncluded;
        this.currentPeriodStart = trialStart;
        this.currentPeriodEnd = trialEnd;
        this.nextRenewalAt = autoConvert ? trialEnd : null;
        this.updatedAt = now;
    }

    public void convertTrial(Instant periodStart, Instant periodEnd, int anchorDay, Instant anchorTimestamp, Instant now) {
        this.status = SubscriptionStatus.ACTIVE;
        this.usageEligible = true;
        this.anchorDay = anchorDay;
        this.anchorTimestamp = anchorTimestamp;
        this.currentPeriodStart = periodStart;
        this.currentPeriodEnd = periodEnd;
        this.nextRenewalAt = periodEnd;
        this.updatedAt = now;
    }

    public void expireTrial(Instant now) {
        this.status = SubscriptionStatus.EXPIRED;
        this.usageEligible = false;
        this.nextRenewalAt = null;
        this.updatedAt = now;
    }

    public void applyPlanAndSeats(UUID planId, UUID versionId, BillingCycle billingCycle, int seatCount, Instant now) {
        this.pricingPlanId = planId;
        this.pricingPlanVersionId = versionId;
        this.billingCycle = billingCycle;
        this.seatCount = seatCount;
        this.updatedAt = now;
    }

    public void renewPeriod(Instant nextStart, Instant nextEnd, Instant now) {
        this.currentPeriodStart = nextStart;
        this.currentPeriodEnd = nextEnd;
        this.nextRenewalAt = this.cancelAtPeriodEnd ? null : nextEnd;
        this.updatedAt = now;
    }

    public void pause(String reason, Instant now) {
        this.status = SubscriptionStatus.PAUSED;
        this.usageEligible = false;
        this.pausedAt = now;
        this.pauseReason = reason;
        this.updatedAt = now;
    }

    public void resume(Instant periodStart, Instant periodEnd, int anchorDay, Instant anchorTimestamp, Instant now) {
        this.status = SubscriptionStatus.ACTIVE;
        this.usageEligible = true;
        this.resumedAt = now;
        this.anchorDay = anchorDay;
        this.anchorTimestamp = anchorTimestamp;
        this.currentPeriodStart = periodStart;
        this.currentPeriodEnd = periodEnd;
        this.nextRenewalAt = this.cancelAtPeriodEnd ? null : periodEnd;
        this.updatedAt = now;
    }

    public void scheduleCancellationAtPeriodEnd(String reason, Instant requestedAt) {
        this.cancelAtPeriodEnd = true;
        this.cancellationRequestedAt = requestedAt;
        this.cancellationEffectiveAt = this.currentPeriodEnd;
        this.cancellationReason = reason;
        this.nextRenewalAt = null;
        this.updatedAt = requestedAt;
    }

    public void cancelImmediately(String reason, Instant effectiveAt, Instant now) {
        this.status = SubscriptionStatus.CANCELLED;
        this.cancelAtPeriodEnd = false;
        this.usageEligible = false;
        this.cancellationRequestedAt = this.cancellationRequestedAt != null ? this.cancellationRequestedAt : now;
        this.cancellationEffectiveAt = effectiveAt;
        this.cancelledAt = now;
        this.cancellationReason = reason;
        this.nextRenewalAt = null;
        this.updatedAt = now;
    }

    public void executeScheduledCancellation(Instant now) {
        this.status = SubscriptionStatus.CANCELLED;
        this.cancelAtPeriodEnd = false;
        this.usageEligible = false;
        this.cancelledAt = now;
        this.nextRenewalAt = null;
        this.updatedAt = now;
    }

    public void markPastDue(Instant now) {
        this.status = SubscriptionStatus.PAST_DUE;
        this.updatedAt = now;
    }

    public void suspendForNonPayment(Instant now) {
        this.status = SubscriptionStatus.SUSPENDED;
        this.usageEligible = false;
        this.updatedAt = now;
    }

    public void reactivateFromDunning(Instant now) {
        this.status = SubscriptionStatus.ACTIVE;
        this.usageEligible = true;
        this.nextRenewalAt = this.cancelAtPeriodEnd ? null : this.currentPeriodEnd;
        this.updatedAt = now;
    }
}
