package com.meterflow.subscription.application;

import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionChangeResponse;
import com.meterflow.subscription.api.SubscriptionHistoryResponse;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.TrialConfigurationResponse;
import com.meterflow.subscription.infrastructure.persistence.ProrationAdjustmentEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionChangeEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionHistoryEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionPeriodEntity;
import com.meterflow.subscription.infrastructure.persistence.TrialConfigurationEntity;

/**
 * Pure static DTO mapper keeping entities encapsulated inside the {@code subscription} module.
 */
final class SubscriptionMapper {

    private SubscriptionMapper() {
    }

    static SubscriptionResponse toResponse(SubscriptionEntity s) {
        return new SubscriptionResponse(
                s.getId(),
                s.getOrganizationId(),
                s.getCustomerId(),
                s.getPricingPlanId(),
                s.getPricingPlanVersionId(),
                s.getCurrency(),
                s.getBillingCycle(),
                s.getStatus(),
                s.getSeatCount(),
                s.isUsageEligible(),
                s.getAnchorDay(),
                s.getStartedAt(),
                s.getCurrentPeriodStart(),
                s.getCurrentPeriodEnd(),
                s.getNextRenewalAt(),
                s.getTrialStart(),
                s.getTrialEnd(),
                s.isTrialAutoConvert(),
                s.isTrialUsageIncluded(),
                s.isCancelAtPeriodEnd(),
                s.getCancellationRequestedAt(),
                s.getCancellationEffectiveAt(),
                s.getCancelledAt(),
                s.getPausedAt(),
                s.getResumedAt(),
                s.getVersion(),
                s.getCreatedAt(),
                s.getUpdatedAt()
        );
    }

    static SubscriptionPeriodResponse toPeriodResponse(SubscriptionPeriodEntity p) {
        return new SubscriptionPeriodResponse(
                p.getId(),
                p.getOrganizationId(),
                p.getSubscriptionId(),
                p.getPricingPlanVersionId(),
                p.getPeriodIndex(),
                p.getPeriodStart(),
                p.getPeriodEnd(),
                p.getGraceEndsAt(),
                p.isTrial(),
                p.getStatus(),
                p.getClosedAt()
        );
    }

    static ProrationAdjustmentResponse toProrationResponse(ProrationAdjustmentEntity a) {
        return new ProrationAdjustmentResponse(
                a.getId(),
                a.getOrganizationId(),
                a.getSubscriptionId(),
                a.getSubscriptionChangeId(),
                a.getOldPlanVersionId(),
                a.getNewPlanVersionId(),
                a.getCurrency(),
                a.getOldRecurringAmount(),
                a.getNewRecurringAmount(),
                a.getPeriodStart(),
                a.getPeriodEnd(),
                a.getEffectiveAt(),
                a.getRemainingDurationSeconds(),
                a.getTotalDurationSeconds(),
                a.getProrationFraction(),
                a.getUnusedOldValue(),
                a.getRemainingNewValue(),
                a.getNetAdjustmentAmount(),
                a.getRoundingMode(),
                a.getCalculatedAt(),
                a.getTracePayload()
        );
    }

    static SubscriptionChangeResponse toChangeResponse(
            SubscriptionChangeEntity c,
            ProrationAdjustmentResponse proration
    ) {
        return new SubscriptionChangeResponse(
                c.getId(),
                c.getOrganizationId(),
                c.getSubscriptionId(),
                c.getChangeType(),
                c.getTiming(),
                c.getStatus(),
                c.getFromPlanId(),
                c.getFromPlanVersionId(),
                c.getToPlanId(),
                c.getToPlanVersionId(),
                c.getFromSeatCount(),
                c.getToSeatCount(),
                c.getEffectiveAt(),
                c.getAppliedAt(),
                c.getReason(),
                c.getRequestedBy(),
                proration,
                c.getCreatedAt()
        );
    }

    static SubscriptionHistoryResponse toHistoryResponse(SubscriptionHistoryEntity h) {
        return new SubscriptionHistoryResponse(
                h.getId(),
                h.getOrganizationId(),
                h.getSubscriptionId(),
                h.getEventType(),
                h.getFromStatus(),
                h.getToStatus(),
                h.getFromPlanVersionId(),
                h.getToPlanVersionId(),
                h.getEffectiveAt(),
                h.getActorUserId(),
                h.getActorIdentity(),
                h.getReason(),
                h.getMetadata(),
                h.getCreatedAt()
        );
    }

    static TrialConfigurationResponse toTrialConfigResponse(TrialConfigurationEntity t) {
        return new TrialConfigurationResponse(
                t.getId(),
                t.getOrganizationId(),
                t.getPricingPlanVersionId(),
                t.getTrialDays(),
                t.isAutoConvertToPaid(),
                t.isUsageIncludedDuringTrial(),
                t.getCreatedAt(),
                t.getUpdatedAt()
        );
    }
}
