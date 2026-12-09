package com.meterflow.subscription.api;

/**
 * Validated lifecycle states of a customer subscription.
 */
public enum SubscriptionStatus {
    PENDING,
    TRIALING,
    ACTIVE,
    PAUSED,
    PAST_DUE,
    SUSPENDED,
    CANCELLED,
    EXPIRED;

    public boolean isTerminal() {
        return this == CANCELLED || this == EXPIRED;
    }
}
