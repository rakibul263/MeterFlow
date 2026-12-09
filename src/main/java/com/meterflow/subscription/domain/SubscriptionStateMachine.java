package com.meterflow.subscription.domain;

import com.meterflow.subscription.api.SubscriptionOperation;
import com.meterflow.subscription.api.SubscriptionStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Explicit subscription lifecycle state machine enforcing allowed transitions and rejecting illegal states cleanly.
 */
@Component
public class SubscriptionStateMachine {

    private static final Map<SubscriptionStatus, Map<SubscriptionOperation, SubscriptionStatus>> TRANSITIONS;

    static {
        EnumMap<SubscriptionStatus, Map<SubscriptionOperation, SubscriptionStatus>> matrix =
                new EnumMap<>(SubscriptionStatus.class);

        EnumMap<SubscriptionOperation, SubscriptionStatus> pending = new EnumMap<>(SubscriptionOperation.class);
        pending.put(SubscriptionOperation.START_TRIAL, SubscriptionStatus.TRIALING);
        pending.put(SubscriptionOperation.ACTIVATE, SubscriptionStatus.ACTIVE);
        pending.put(SubscriptionOperation.CANCEL_IMMEDIATE, SubscriptionStatus.CANCELLED);
        matrix.put(SubscriptionStatus.PENDING, Map.copyOf(pending));

        EnumMap<SubscriptionOperation, SubscriptionStatus> trialing = new EnumMap<>(SubscriptionOperation.class);
        trialing.put(SubscriptionOperation.TRIAL_CONVERSION, SubscriptionStatus.ACTIVE);
        trialing.put(SubscriptionOperation.TRIAL_EXPIRATION, SubscriptionStatus.EXPIRED);
        trialing.put(SubscriptionOperation.CANCEL_IMMEDIATE, SubscriptionStatus.CANCELLED);
        matrix.put(SubscriptionStatus.TRIALING, Map.copyOf(trialing));

        EnumMap<SubscriptionOperation, SubscriptionStatus> active = new EnumMap<>(SubscriptionOperation.class);
        active.put(SubscriptionOperation.PAUSE, SubscriptionStatus.PAUSED);
        active.put(SubscriptionOperation.PLAN_CHANGE, SubscriptionStatus.ACTIVE);
        active.put(SubscriptionOperation.SCHEDULE_PLAN_CHANGE, SubscriptionStatus.ACTIVE);
        active.put(SubscriptionOperation.RENEW_PERIOD, SubscriptionStatus.ACTIVE);
        active.put(SubscriptionOperation.CANCEL_AT_PERIOD_END, SubscriptionStatus.ACTIVE);
        active.put(SubscriptionOperation.CANCEL_IMMEDIATE, SubscriptionStatus.CANCELLED);
        active.put(SubscriptionOperation.EXECUTE_SCHEDULED_CANCELLATION, SubscriptionStatus.CANCELLED);
        active.put(SubscriptionOperation.MARK_PAST_DUE, SubscriptionStatus.PAST_DUE);
        matrix.put(SubscriptionStatus.ACTIVE, Map.copyOf(active));

        EnumMap<SubscriptionOperation, SubscriptionStatus> paused = new EnumMap<>(SubscriptionOperation.class);
        paused.put(SubscriptionOperation.RESUME, SubscriptionStatus.ACTIVE);
        paused.put(SubscriptionOperation.CANCEL_IMMEDIATE, SubscriptionStatus.CANCELLED);
        matrix.put(SubscriptionStatus.PAUSED, Map.copyOf(paused));

        EnumMap<SubscriptionOperation, SubscriptionStatus> pastDue = new EnumMap<>(SubscriptionOperation.class);
        pastDue.put(SubscriptionOperation.SUSPEND_FOR_NON_PAYMENT, SubscriptionStatus.SUSPENDED);
        pastDue.put(SubscriptionOperation.REACTIVATE_FROM_DUNNING, SubscriptionStatus.ACTIVE);
        pastDue.put(SubscriptionOperation.CANCEL_IMMEDIATE, SubscriptionStatus.CANCELLED);
        matrix.put(SubscriptionStatus.PAST_DUE, Map.copyOf(pastDue));

        EnumMap<SubscriptionOperation, SubscriptionStatus> suspended = new EnumMap<>(SubscriptionOperation.class);
        suspended.put(SubscriptionOperation.REACTIVATE_FROM_DUNNING, SubscriptionStatus.ACTIVE);
        suspended.put(SubscriptionOperation.CANCEL_IMMEDIATE, SubscriptionStatus.CANCELLED);
        matrix.put(SubscriptionStatus.SUSPENDED, Map.copyOf(suspended));

        matrix.put(SubscriptionStatus.CANCELLED, Map.of());
        matrix.put(SubscriptionStatus.EXPIRED, Map.of());

        TRANSITIONS = Map.copyOf(matrix);
    }

    public SubscriptionStatus validateTransition(SubscriptionStatus currentStatus, SubscriptionOperation operation) {
        if (currentStatus == null || operation == null) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_STATE_TRANSITION,
                    "Subscription status and operation are required."
            );
        }
        Map<SubscriptionOperation, SubscriptionStatus> allowed = TRANSITIONS.getOrDefault(currentStatus, Map.of());
        SubscriptionStatus next = allowed.get(operation);
        if (next == null) {
            throw new SubscriptionException(
                    SubscriptionErrorCode.INVALID_STATE_TRANSITION,
                    "Operation " + operation + " is not permitted when subscription status is " + currentStatus + "."
            );
        }
        return next;
    }

    public boolean isAllowed(SubscriptionStatus currentStatus, SubscriptionOperation operation) {
        if (currentStatus == null || operation == null) {
            return false;
        }
        return TRANSITIONS.getOrDefault(currentStatus, Map.of()).containsKey(operation);
    }
}
