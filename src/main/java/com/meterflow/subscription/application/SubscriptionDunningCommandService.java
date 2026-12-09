package com.meterflow.subscription.application;

import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.subscription.api.SubscriptionChangedEvent;
import com.meterflow.subscription.api.SubscriptionDunningApi;
import com.meterflow.subscription.api.SubscriptionHistoryEventType;
import com.meterflow.subscription.api.SubscriptionOperation;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.domain.SubscriptionStateMachine;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional coordinator executing validated dunning state transitions on subscriptions
 * while preserving {@link SubscriptionStateMachine} invariants and immutable audit history.
 */
@Service
public class SubscriptionDunningCommandService implements SubscriptionDunningApi {

    private final SubscriptionJpaRepository subscriptionRepository;
    private final SubscriptionStateMachine stateMachine;
    private final SubscriptionHistoryRecorder historyRecorder;
    private final AuditRecorder auditRecorder;
    private final ApplicationEventPublisher eventPublisher;
    private final ClockProvider clockProvider;

    public SubscriptionDunningCommandService(
            SubscriptionJpaRepository subscriptionRepository,
            SubscriptionStateMachine stateMachine,
            SubscriptionHistoryRecorder historyRecorder,
            AuditRecorder auditRecorder,
            ApplicationEventPublisher eventPublisher,
            ClockProvider clockProvider
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.stateMachine = stateMachine;
        this.historyRecorder = historyRecorder;
        this.auditRecorder = auditRecorder;
        this.eventPublisher = eventPublisher;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional
    public Optional<SubscriptionResponse> markPastDue(
            UUID organizationId,
            UUID subscriptionId,
            UUID actorUserId,
            String actorIdentity,
            String reason
    ) {
        if (subscriptionId == null) {
            return Optional.empty();
        }
        Optional<SubscriptionEntity> opt = subscriptionRepository.findForUpdateByIdAndOrganizationId(subscriptionId, organizationId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        SubscriptionEntity sub = opt.get();
        if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
            applyPastDueTransition(sub, actorUserId, actorIdentity, reason, clockProvider.now());
        }
        return Optional.of(SubscriptionMapper.toResponse(sub));
    }

    @Override
    @Transactional
    public Optional<SubscriptionResponse> suspendSubscriptionForNonPayment(
            UUID organizationId,
            UUID subscriptionId,
            UUID actorUserId,
            String actorIdentity,
            String reason
    ) {
        if (subscriptionId == null) {
            return Optional.empty();
        }
        Optional<SubscriptionEntity> opt = subscriptionRepository.findForUpdateByIdAndOrganizationId(subscriptionId, organizationId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        SubscriptionEntity sub = opt.get();
        Instant now = clockProvider.now();
        if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
            applyPastDueTransition(sub, actorUserId, actorIdentity, reason, now);
        }
        if (sub.getStatus() == SubscriptionStatus.PAST_DUE) {
            applySuspendTransition(sub, actorUserId, actorIdentity, reason, now);
        }
        return Optional.of(SubscriptionMapper.toResponse(sub));
    }

    @Override
    @Transactional
    public List<SubscriptionResponse> suspendCustomerSubscriptionsForNonPayment(
            UUID organizationId,
            UUID customerId,
            UUID actorUserId,
            String actorIdentity,
            String reason
    ) {
        Instant now = clockProvider.now();
        List<SubscriptionEntity> subs = subscriptionRepository
                .findForUpdateCustomerBillableSubscriptions(organizationId, customerId);
        List<SubscriptionResponse> updated = new ArrayList<>();
        for (SubscriptionEntity sub : subs) {
            if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
                applyPastDueTransition(sub, actorUserId, actorIdentity, reason, now);
            }
            if (sub.getStatus() == SubscriptionStatus.PAST_DUE) {
                applySuspendTransition(sub, actorUserId, actorIdentity, reason, now);
                updated.add(SubscriptionMapper.toResponse(sub));
            }
        }
        return updated;
    }

    @Override
    @Transactional
    public List<SubscriptionResponse> reactivateCustomerSubscriptionsFromDunning(
            UUID organizationId,
            UUID customerId,
            Set<UUID> stillBlockedSubscriptionIds,
            UUID actorUserId,
            String actorIdentity,
            String reason
    ) {
        Instant now = clockProvider.now();
        Set<UUID> blocked = stillBlockedSubscriptionIds != null ? stillBlockedSubscriptionIds : Set.of();
        List<SubscriptionEntity> subs = subscriptionRepository
                .findForUpdateCustomerBillableSubscriptions(organizationId, customerId);
        List<SubscriptionResponse> reactivated = new ArrayList<>();
        for (SubscriptionEntity sub : subs) {
            if (blocked.contains(sub.getId())) {
                continue;
            }
            if (sub.getStatus() == SubscriptionStatus.PAST_DUE || sub.getStatus() == SubscriptionStatus.SUSPENDED) {
                applyReactivateTransition(sub, actorUserId, actorIdentity, reason, now);
                reactivated.add(SubscriptionMapper.toResponse(sub));
            }
        }
        return reactivated;
    }

    private void applyPastDueTransition(
            SubscriptionEntity sub,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Instant now
    ) {
        SubscriptionStatus fromStatus = sub.getStatus();
        SubscriptionStatus toStatus = stateMachine.validateTransition(fromStatus, SubscriptionOperation.MARK_PAST_DUE);
        sub.markPastDue(now);
        subscriptionRepository.saveAndFlush(sub);

        recordAndPublish(
                sub,
                SubscriptionHistoryEventType.MARKED_PAST_DUE,
                fromStatus,
                toStatus,
                actorUserId,
                actorIdentity,
                reason,
                "SUBSCRIPTION_MARKED_PAST_DUE",
                now
        );
    }

    private void applySuspendTransition(
            SubscriptionEntity sub,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Instant now
    ) {
        SubscriptionStatus fromStatus = sub.getStatus();
        SubscriptionStatus toStatus = stateMachine.validateTransition(
                fromStatus, SubscriptionOperation.SUSPEND_FOR_NON_PAYMENT);
        sub.suspendForNonPayment(now);
        subscriptionRepository.saveAndFlush(sub);

        recordAndPublish(
                sub,
                SubscriptionHistoryEventType.SUSPENDED_FOR_NON_PAYMENT,
                fromStatus,
                toStatus,
                actorUserId,
                actorIdentity,
                reason,
                "SUBSCRIPTION_SUSPENDED_FOR_NON_PAYMENT",
                now
        );
    }

    private void applyReactivateTransition(
            SubscriptionEntity sub,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Instant now
    ) {
        SubscriptionStatus fromStatus = sub.getStatus();
        SubscriptionStatus toStatus = stateMachine.validateTransition(
                fromStatus, SubscriptionOperation.REACTIVATE_FROM_DUNNING);
        sub.reactivateFromDunning(now);
        subscriptionRepository.saveAndFlush(sub);

        recordAndPublish(
                sub,
                SubscriptionHistoryEventType.REACTIVATED_FROM_DUNNING,
                fromStatus,
                toStatus,
                actorUserId,
                actorIdentity,
                reason,
                "SUBSCRIPTION_REACTIVATED_FROM_DUNNING",
                now
        );
    }

    private void recordAndPublish(
            SubscriptionEntity sub,
            SubscriptionHistoryEventType historyEventType,
            SubscriptionStatus fromStatus,
            SubscriptionStatus toStatus,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            String auditAction,
            Instant now
    ) {
        String safeActor = actorIdentity != null && !actorIdentity.isBlank() ? actorIdentity : "SYSTEM_DUNNING";
        String safeReason = reason != null && !reason.isBlank() ? reason : historyEventType.name();
        historyRecorder.record(
                sub.getOrganizationId(),
                sub.getId(),
                historyEventType,
                fromStatus,
                toStatus,
                sub.getPricingPlanVersionId(),
                sub.getPricingPlanVersionId(),
                now,
                actorUserId,
                safeActor,
                safeReason,
                Map.of("usageEligible", sub.isUsageEligible())
        );
        eventPublisher.publishEvent(new SubscriptionChangedEvent(
                sub.getId(),
                sub.getOrganizationId(),
                null,
                historyEventType,
                fromStatus,
                toStatus,
                sub.getPricingPlanVersionId(),
                sub.getPricingPlanVersionId(),
                now
        ));
        auditRecorder.record(new AuditEventCommand(
                actorUserId,
                actorUserId != null ? "USER" : "SYSTEM",
                sub.getOrganizationId(),
                auditAction,
                "SUBSCRIPTION",
                sub.getId(),
                Map.of(
                        "fromStatus", fromStatus.name(),
                        "toStatus", toStatus.name(),
                        "reason", safeReason
                ),
                null
        ));
    }
}
