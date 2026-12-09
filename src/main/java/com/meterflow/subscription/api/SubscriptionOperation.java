package com.meterflow.subscription.api;

/**
 * Explicit lifecycle operations guarded by the subscription state machine.
 */
public enum SubscriptionOperation {
    START_TRIAL,
    ACTIVATE,
    TRIAL_CONVERSION,
    TRIAL_EXPIRATION,
    PAUSE,
    RESUME,
    PLAN_CHANGE,
    SCHEDULE_PLAN_CHANGE,
    RENEW_PERIOD,
    CANCEL_IMMEDIATE,
    CANCEL_AT_PERIOD_END,
    EXECUTE_SCHEDULED_CANCELLATION,
    MARK_PAST_DUE,
    SUSPEND_FOR_NON_PAYMENT,
    REACTIVATE_FROM_DUNNING
}
