package com.meterflow.subscription.api;

/**
 * Lifecycle state of a requested subscription change record.
 */
public enum SubscriptionChangeStatus {
    PENDING,
    APPLIED,
    CANCELLED,
    SUPERSEDED
}
