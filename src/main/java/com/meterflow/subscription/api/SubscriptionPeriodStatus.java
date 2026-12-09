package com.meterflow.subscription.api;

/**
 * Accounting lifecycle state of a subscription billing period window.
 */
public enum SubscriptionPeriodStatus {
    OPEN,
    CLOSED_IN_GRACE,
    FINALIZED_CLOSED
}
